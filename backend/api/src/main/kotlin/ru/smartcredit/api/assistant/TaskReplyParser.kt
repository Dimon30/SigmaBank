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
class TaskReplyParser(private val json: Jsonb) {
    fun read(raw: String): ParsedTask? = runCatching {
        val node = json.tree(AssistantReplyText.extractJson(raw) ?: return@runCatching null)
        fun field(vararg names: String) = names.map { node.path(it) }.firstOrNull { !it.isMissingNode && !it.isNull }
        val purpose = field("purpose")?.asString("")?.uppercase()?.let { p -> Purpose.entries.firstOrNull { it.name == p } }
        val amount = field("amount", "sum")?.takeIf { it.isNumber }?.decimalValue()
            ?.takeIf { it >= BigDecimal(50_000) && it <= BigDecimal(1_000_000_000) }?.setScale(0, RoundingMode.HALF_UP)
        val term = field("termMonths", "term_months", "term")?.takeIf { it.isNumber }?.asInt()?.takeIf { it in 1..120 }
        if (purpose == null && amount == null && term == null) null
        else ParsedTask(purpose, purpose?.title, amount, term, AnswerSource.AI)
    }.getOrNull()

}
