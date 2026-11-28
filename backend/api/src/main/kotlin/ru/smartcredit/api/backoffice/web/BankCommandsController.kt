package ru.smartcredit.api.backoffice.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.EmployeeInfoRequest
import ru.smartcredit.api.backoffice.usecase.BankService
import java.util.UUID

@RestController
@RequestMapping("/api/v1/bank/applications")
@Tag(name = "bank-applications", description = "Рабочее место: очередь заявок, досье клиента, решения специалиста")
class BankCommandsController(private val bank: BankService) {

    @PostMapping("/{id}/assign")
    @Operation(operationId = "assign", summary = "Взять заявку в работу")
    fun assign(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = bank.assign(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/assign/{assigneeId}")
    @Operation(operationId = "assignToAnalyst", summary = "Назначить заявку аналитику из портфеля руководителя")
    fun assignToAnalyst(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable assigneeId: UUID) =
        bank.assign(CurrentUser.from(jwt), id, assigneeId)

    @PostMapping("/{id}/decision")
    @Operation(operationId = "decide", summary = "Решение специалиста по заявке на ручном рассмотрении (одобрить, иные условия, отказ)")
    fun decide(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody request: EmployeeDecisionRequest,
    ) = bank.decide(CurrentUser.from(jwt), id, request, idempotencyKey)

    @PostMapping("/{id}/info-request")
    @Operation(operationId = "requestInfo", summary = "Запросить у клиента информацию или документы")
    fun requestInfo(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: EmployeeInfoRequest) =
        bank.requestInfo(CurrentUser.from(jwt), id, request)
}
