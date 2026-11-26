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
class DossierSummaryService internal constructor(private val llm: LlmClient, private val context: DossierSummaryContext, private val parser: DossierReplyParser, private val json: Jsonb, private val props: AppProperties) {
    private val summaries = ConcurrentHashMap<String, DossierSummary>()
    fun summary(user: CurrentUser, applicationId: UUID): DossierSummary {
        val input = context.read(user, applicationId)
        val key = input.key
        summaries[key]?.let { return it }
        val ai = llm.chat(SUMMARY_SYSTEM, json.write(input.facts), SUMMARY_SCHEMA, 450, props.llm.answerTimeout)?.let { parser.read(it, llm.model) }
        val result = ai ?: input.template
        if (summaries.size > 500) summaries.clear()
        summaries[key] = result
        return result
    }

    companion object {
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
        )    }
}
