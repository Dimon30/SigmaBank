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
