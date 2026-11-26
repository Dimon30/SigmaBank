package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Откуда ответ: от модели или по шаблону — интерфейс помечает это для пользователя. */
enum class AnswerSource { AI, TEMPLATE }

data class ParseRequest(val text: String = "")

data class ParsedTask(
    val purpose: Purpose?,
    val purposeTitle: String?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val source: AnswerSource,
)

data class Explanation(val text: String, val source: AnswerSource, val model: String?)

data class DossierSummary(
    val summary: String,
    val risks: List<String>,
    val strengths: List<String>,
    val questions: List<String>,
    val source: AnswerSource,
    val model: String?,
    val generatedAt: OffsetDateTime,
)

/**
 * ИИ-помощник: разбор задачи клиента, объяснение статуса и решения простыми словами, саммари досье
 * для аналитика. ИИ не принимает и не меняет решений: работает только с уже посчитанными фактами.
 * Без LLM каждая функция отвечает по шаблону.
 */
@Service
class AssistantService(
    private val llm: LlmClient,
    private val applications: ApplicationQueryService,
    private val bank: BankDossierQueryService,
    private val json: Jsonb,
    private val props: AppProperties,
) {
    private val summaries = ConcurrentHashMap<String, DossierSummary>()

    // ---------------------------------------------------------------- разбор задачи клиента

    fun parse(text: String): ParsedTask {
        val clean = text.trim().take(MAX_TEXT)
        if (clean.length < 3) throw BadRequestException("EMPTY_TEXT", "Опишите задачу хотя бы парой слов")
        val ai = llm.chat(PARSE_SYSTEM, Redact.text(clean), PARSE_SCHEMA, 120, props.llm.parseTimeout)?.let { parseAi(it) }
        return ai ?: TaskParser.parse(clean)
    }

    private fun parseAi(raw: String): ParsedTask? = runCatching {
        val node = json.tree(extractJson(raw) ?: return@runCatching null)
        fun field(vararg names: String) = names.map { node.path(it) }.firstOrNull { !it.isMissingNode && !it.isNull }
        val purpose = field("purpose")?.asString("")?.uppercase()?.let { p -> Purpose.entries.firstOrNull { it.name == p } }
        val amount = field("amount", "sum")?.takeIf { it.isNumber }?.decimalValue()
            ?.takeIf { it >= BigDecimal(50_000) && it <= BigDecimal(1_000_000_000) }?.setScale(0, RoundingMode.HALF_UP)
        val term = field("termMonths", "term_months", "term")?.takeIf { it.isNumber }?.asInt()?.takeIf { it in 1..120 }
        if (purpose == null && amount == null && term == null) null
        else ParsedTask(purpose, purpose?.title, amount, term, AnswerSource.AI)
    }.getOrNull()

    // ---------------------------------------------------------------- объяснение для клиента

    fun explain(user: CurrentUser, applicationId: UUID): Explanation {
        val app = applications.view(user, applicationId)
        val template = ApplicationExplanationTemplate.render(app)
        val facts = ApplicationAssistantFacts.read(app)
        val ai = llm.chat(EXPLAIN_SYSTEM, json.write(facts), null, 220, props.llm.answerTimeout)
            ?.let(::cleanText)?.takeIf { it.length in 20..1200 }
        return if (ai != null) Explanation(ai, AnswerSource.AI, llm.model) else Explanation(template, AnswerSource.TEMPLATE, null)
    }

    // ---------------------------------------------------------------- саммари досье для аналитика

    fun summary(user: CurrentUser, applicationId: UUID): DossierSummary {
        val dossier = bank.dossier(user, applicationId)
        val key = "$applicationId:${dossier.timeline.lastOrNull()?.id}:${dossier.documents.size}"
        summaries[key]?.let { return it }
        val facts = DossierAssistantFacts.read(dossier)
        val ai = llm.chat(SUMMARY_SYSTEM, json.write(facts), SUMMARY_SCHEMA, 450, props.llm.answerTimeout)?.let(::summaryAi)
        val result = ai ?: DossierSummaryTemplate.render(dossier)
        if (summaries.size > 500) summaries.clear()
        summaries[key] = result
        return result
    }

    private fun summaryAi(raw: String): DossierSummary? = runCatching {
        val node = json.tree(extractJson(raw) ?: return@runCatching null)
        fun list(name: String, max: Int) = node.path(name).let { arr -> (0 until arr.size()).map { cleanText(arr.get(it).asString("")) } }
            .filter { it.length in 3..300 }.take(max)
        val summary = cleanText(node.path("summary").asString("")).takeIf { it.length in 20..800 } ?: return@runCatching null
        DossierSummary(summary, list("risks", 4), list("strengths", 3), list("questions", 3), AnswerSource.AI, llm.model, OffsetDateTime.now())
    }.getOrNull()

    /**
     * JSON из ответа модели. Ollama с GGUF-моделями соблюдает схему из format, а движок MLX — нет:
     * модель может обернуть JSON в markdown или добавить текст. Берём объект от первой «{» до последней «}».
     */
    private fun extractJson(raw: String): String? {
        val text = raw.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start >= 0 && end > start) text.substring(start, end + 1) else null
    }

    /** Ответ модели без служебной разметки рассуждений и лишних пробелов. */
    private fun cleanText(text: String) = text.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("\\s+"), " ").trim()

    companion object {
        private const val MAX_TEXT = 1000

        private val PARSE_SYSTEM = """
            Ты разбираешь запрос предпринимателя на кредит. Определи цель кредита, сумму в рублях и срок в месяцах.
            Цели: WORKING_CAPITAL — оборотные средства, закупка товара и сырья, зарплаты, налоги; EQUIPMENT — оборудование,
            техника, транспорт; EXPANSION — расширение бизнеса, новая точка, ремонт помещения; CASH_GAP — кассовый разрыв,
            отсрочка платежей покупателей; CONTRACT — исполнение контракта или тендера.
            Если чего-то нет в тексте — верни null. Не выдумывай.
            Ответь только JSON без пояснений: {"purpose": "EQUIPMENT", "amount": 3000000, "termMonths": 36}.
        """.trimIndent()

        private val PARSE_SCHEMA: Map<String, Any?> = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "purpose" to mapOf("type" to listOf("string", "null"), "enum" to Purpose.entries.map { it.name } + listOf(null)),
                "amount" to mapOf("type" to listOf("number", "null")),
                "termMonths" to mapOf("type" to listOf("integer", "null")),
            ),
            "required" to listOf("purpose", "amount", "termMonths"),
        )

        private val EXPLAIN_SYSTEM = """
            Ты помощник в кредитном кабинете банка для малого бизнеса. Объясни клиенту простыми словами, что происходит
            с его заявкой и что ему сделать дальше. Используй только переданные факты, ничего не добавляй и не обещай.
            Не меняй цифры и условия. 2–4 коротких предложения, без приветствия, без списков, по-русски.
        """.trimIndent()

        private val SUMMARY_SYSTEM = """
            Ты помогаешь кредитному аналитику банка разобрать заявку малого бизнеса. По переданным фактам досье составь:
            summary — 2–3 предложения о заявке и главном; risks — до 4 рисков; strengths — до 3 сильных сторон;
            questions — до 3 вопросов, которые стоит задать клиенту. Пиши по-русски, коротко, только на основе фактов,
            ничего не выдумывай. Не принимай решение и не советуй одобрить или отказать — это делает аналитик.
            Ответь только JSON без пояснений: {"summary": "...", "risks": ["..."], "strengths": ["..."], "questions": ["..."]}.
        """.trimIndent()

        private val SUMMARY_SCHEMA: Map<String, Any?> = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "summary" to mapOf("type" to "string"),
                "risks" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                "strengths" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                "questions" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            ),
            "required" to listOf("summary", "risks", "strengths", "questions"),
        )
    }
}

@RestController
@Tag(name = "assistant", description = "ИИ-помощник с шаблонными ответами, если модель недоступна")
class AssistantController(private val service: AssistantService) {

    @PostMapping("/api/v1/client/assistant/parse")
    @Operation(summary = "Разобрать задачу клиента, описанную своими словами: цель, сумма, срок")
    fun parse(@RequestBody request: ParseRequest) = service.parse(request.text)

    @GetMapping("/api/v1/client/applications/{id}/explanation")
    @Operation(summary = "Объяснить статус и решение по заявке простыми словами")
    fun explain(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.explain(CurrentUser.from(jwt), id)

    @GetMapping("/api/v1/bank/applications/{id}/summary")
    @Operation(summary = "Саммари досье для аналитика: главное, риски, сильные стороны, вопросы клиенту")
    fun summary(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.summary(CurrentUser.from(jwt), id)
}

/**
 * Тексты для модели без персональных данных и реквизитов: email, российские номера телефонов и длинные
 * последовательности цифр (ИНН, ОГРН, номера счетов) заменяются многоточием. Суммы вида «3 500 000» не трогаются.
 */
object Redact {
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")
    private val PHONE = Regex("(?:\\+7|\\b8)[\\s(-]*\\d{3}[\\s)-]*\\d{3}[\\s-]*\\d{2}[\\s-]*\\d{2}")
    private val LONG_NUMBER = Regex("\\d{10,20}")

    fun text(value: String): String = value.replace(EMAIL, "…").replace(PHONE, "…").replace(LONG_NUMBER, "…")
}

/** Разбор задачи без LLM: ключевые слова, суммы («1,5 млн», «500 тыс») и сроки («на 2 года», «18 мес»). */
object TaskParser {
    private val PURPOSES = listOf(
        Purpose.CASH_GAP to Regex("кассов|разрыв|отсрочк|платят позже|дебитор"),
        Purpose.CONTRACT to Regex("контракт|тендер|госзаказ|44-фз|223-фз"),
        Purpose.EQUIPMENT to Regex("оборудован|станок|станк|техник|машин|автомоб|грузовик|транспорт|печь|кофемашин|трактор"),
        Purpose.EXPANSION to Regex("откры|нов(ую|ая|ой) точк|филиал|расшир|ремонт|помещени|второй магазин|вторую кофейн"),
        Purpose.WORKING_CAPITAL to Regex("товар|закуп|сырь|зарплат|оборот|налог|материал|сезон"),
    )

    fun parse(text: String): ParsedTask {
        val t = text.lowercase().replace('ё', 'е')
        val purpose = PURPOSES.firstOrNull { (_, re) -> re.containsMatchIn(t) }?.first
        return ParsedTask(purpose, purpose?.title, amount(t), term(t), AnswerSource.TEMPLATE)
    }

    private fun amount(t: String): BigDecimal? {
        val m = Regex("(\\d[\\d\\s]*(?:[.,]\\d+)?)\\s*(млн|миллион|тыс|т\\.? ?р|к\\b|руб|₽|р\\.)?").findAll(t)
            .mapNotNull { r ->
                val number = r.groupValues[1].replace(" ", "").replace(',', '.').toBigDecimalOrNull() ?: return@mapNotNull null
                val unit = r.groupValues[2]
                val value = when {
                    unit.startsWith("млн") || unit.startsWith("миллион") -> number.multiply(BigDecimal(1_000_000))
                    unit.startsWith("тыс") || unit.startsWith("т") || unit == "к" -> number.multiply(BigDecimal(1_000))
                    else -> number
                }
                value.takeIf { it >= BigDecimal(50_000) }
            }.maxOrNull()
        return m?.setScale(0, RoundingMode.HALF_UP)
    }

    private val WORD_YEARS = mapOf("один" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4, "пять" to 5)

    private fun term(t: String): Int? {
        if ("полгода" in t || "пол года" in t) return 6
        if ("полтора" in t) return 18
        Regex("(\\d{1,2}|один|два|три|четыре|пять)\\s+(?:года?|лет)?\\s*с\\s+половиной").find(t)?.let {
            val years = it.groupValues[1].toIntOrNull() ?: WORD_YEARS.getValue(it.groupValues[1])
            return years * 12 + 6
        }
        Regex("(один|два|три|четыре|пять)\\s+(?:года|год|лет)").find(t)?.let { return WORD_YEARS.getValue(it.groupValues[1]) * 12 }
        Regex("(\\d{1,3})\\s*(мес|месяц)").find(t)?.let { return it.groupValues[1].toInt().takeIf { m -> m in 1..120 } }
        Regex("(\\d{1,2})\\s*(год|года|лет)").find(t)?.let { return (it.groupValues[1].toInt() * 12).takeIf { m -> m in 1..120 } }
        if (Regex("на (один )?год").containsMatchIn(t)) return 12
        return null
    }
}
