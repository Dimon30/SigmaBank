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

@Service
class AssistantService(private val llm: LlmClient, private val parser: TaskReplyParser, private val props: AppProperties) {
    fun parse(text: String): ParsedTask {
        val clean = text.trim().take(MAX_TEXT)
        if (clean.length < 3) throw BadRequestException("EMPTY_TEXT", "Опишите задачу хотя бы парой слов")
        val ai = llm.chat(PARSE_SYSTEM, Redact.text(clean), PARSE_SCHEMA, 120, props.llm.parseTimeout)?.let { parser.read(it) }
        return ai ?: TaskParser.parse(clean)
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
