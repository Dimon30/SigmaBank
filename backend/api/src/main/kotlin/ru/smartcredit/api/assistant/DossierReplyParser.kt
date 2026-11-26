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
class DossierReplyParser(private val json: Jsonb) {
    fun read(raw: String, model: String): DossierSummary? = runCatching {
        val node = json.tree(AssistantReplyText.extractJson(raw) ?: return@runCatching null)
        fun list(name: String, max: Int) = node.path(name).let { arr -> (0 until arr.size()).map { AssistantReplyText.cleanText(arr.get(it).asString("")) } }
            .filter { it.length in 3..300 }.take(max)
        val summary = AssistantReplyText.cleanText(node.path("summary").asString("")).takeIf { it.length in 20..800 } ?: return@runCatching null
        DossierSummary(summary, list("risks", 4), list("strengths", 3), list("questions", 3), AnswerSource.AI, model, OffsetDateTime.now())
    }.getOrNull()

}
