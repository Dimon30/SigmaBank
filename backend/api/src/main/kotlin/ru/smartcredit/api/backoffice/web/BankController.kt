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
import ru.smartcredit.api.backoffice.query.BankQueryService
import ru.smartcredit.api.backoffice.usecase.BankService
import java.util.UUID

@RestController
@RequestMapping("/api/v1/bank/applications")
@Tag(name = "bank-applications", description = "Рабочее место: очередь заявок, досье клиента, решения специалиста")
class BankController(private val bank: BankService, private val queries: BankQueryService) {

    @GetMapping
    @Operation(summary = "Очередь заявок: группы, поиск по номеру, компании или ИНН, «мои»")
    fun queue(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) group: QueueGroup?,
        @RequestParam(required = false, defaultValue = "false") mine: Boolean,
        @RequestParam(required = false) q: String?,
    ) = queries.queue(group, mine, q, CurrentUser.from(jwt))

    @GetMapping("/{id}")
    @Operation(summary = "Досье: заявка, компания, ответы источников, скоринг с разбором факторов, решения, история")
    fun dossier(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = queries.dossier(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/assign")
    @Operation(summary = "Взять заявку в работу")
    fun assign(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = bank.assign(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/decision")
    @Operation(summary = "Решение специалиста по заявке на ручном рассмотрении (одобрить, иные условия, отказ)")
    fun decide(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody request: EmployeeDecisionRequest,
    ) = bank.decide(CurrentUser.from(jwt), id, request, idempotencyKey)

    @PostMapping("/{id}/info-request")
    @Operation(summary = "Запросить у клиента информацию или документы")
    fun requestInfo(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: EmployeeInfoRequest) =
        bank.requestInfo(CurrentUser.from(jwt), id, request)
}
