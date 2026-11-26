package ru.smartcredit.api.backoffice.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.EmployeeInfoRequest
import ru.smartcredit.api.backoffice.QueueGroup
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import ru.smartcredit.api.backoffice.usecase.BankService
import java.util.UUID

@RestController
@RequestMapping("/api/v1/bank/applications")
@Tag(name = "bank-applications", description = "Рабочее место: очередь заявок, досье клиента, решения специалиста")
class BankDossierController(private val queries: ru.smartcredit.api.backoffice.query.BankDossierQueryService) {

    @GetMapping("/{id}")
    @Operation(operationId = "dossier", summary = "Досье: заявка, компания, ответы источников, скоринг с разбором факторов, решения, история")
    fun dossier(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = queries.dossier(CurrentUser.from(jwt), id)
}
