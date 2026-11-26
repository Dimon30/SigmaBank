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

internal data class ExplanationInput(val template: String, val facts: Map<String, Any?>)
internal data class SummaryInput(val key: String, val template: DossierSummary, val facts: Map<String, Any?>)
@Service
internal class ApplicationExplanationContext(private val applications: ApplicationQueryService) {
    fun read(user: CurrentUser, id: UUID): ExplanationInput {
        val app = applications.view(user, id)
        return ExplanationInput(ApplicationExplanationTemplate.render(app), ApplicationAssistantFacts.read(app))
    }
}
@Service
internal class DossierSummaryContext(private val bank: BankDossierQueryService) {
    fun read(user: CurrentUser, id: UUID): SummaryInput {
        val dossier = bank.dossier(user, id)
        val key = "$id:${dossier.timeline.lastOrNull()?.id}:${dossier.documents.size}"
        return SummaryInput(key, DossierSummaryTemplate.render(dossier), DossierAssistantFacts.read(dossier))
    }
}
