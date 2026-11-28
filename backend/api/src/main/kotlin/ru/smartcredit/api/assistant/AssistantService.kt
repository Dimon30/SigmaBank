package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.product.Purpose

@Service
class AssistantService(
    private val llm: LlmClient,
    private val parser: TaskReplyParser,
    private val props: AppProperties,
    private val routerAi: RouterAiClient,
) {
    /** Свободный текст клиента обрабатывается локально. */
    fun parse(text: String): ParsedTask = parseWith(text, llm::chat)

    /** Вызывается только после отбора чисел, единиц и категории из задачи клиента. */
    internal fun parseDraftEvidence(evidence: DraftRequestEvidence): ParsedTask {
        val text = evidence.modelInput()
        if (props.llm.provider == AppProperties.LlmProvider.OLLAMA) return parse(text)
        return parseWith(text, routerAi::chat)
    }

    private fun parseWith(
        text: String,
        generate: (String, String, Map<String, Any?>, Int, java.time.Duration) -> String?,
    ): ParsedTask {
        val clean = text.trim().take(MAX_TEXT)
        if (clean.length < 3) throw BadRequestException("EMPTY_TEXT", "Опишите задачу хотя бы парой слов")
        val reply = generate(PARSE_SYSTEM, Redact.text(clean), PARSE_SCHEMA, 120, props.llm.parseTimeout)
        return reply?.let(parser::read) ?: TaskParser.parse(clean)
    }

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

    }
}
