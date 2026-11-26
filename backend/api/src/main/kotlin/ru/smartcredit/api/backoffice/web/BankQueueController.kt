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
class BankQueueController(private val queries: ru.smartcredit.api.backoffice.query.BankQueueQueryService) {

    @GetMapping
    @Operation(operationId = "queue", summary = "Очередь заявок: группы, поиск по номеру, компании или ИНН, «мои»")
    fun queue(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) group: QueueGroup?,
        @RequestParam(required = false, defaultValue = "false") mine: Boolean,
        @RequestParam(required = false) q: String?,
    ) = queries.queue(group, mine, q, CurrentUser.from(jwt))
}
