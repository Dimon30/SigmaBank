package ru.smartcredit.api.inperson

import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@RequestMapping("/api/v1/sales/in-person-drafts")
class SalesInPersonDraftController(private val drafts: InPersonDrafts) {
    @GetMapping
    @Operation(operationId = "listInPersonDrafts", summary = "Очные черновики вошедшего агента")
    fun list(@AuthenticationPrincipal jwt: Jwt) = drafts.forAgent(CurrentUser.from(jwt))

    @PostMapping
    @Operation(operationId = "createInPersonDraft", summary = "Создать очный черновик для организации или ИП")
    fun create(@AuthenticationPrincipal jwt: Jwt, @RequestHeader("Idempotency-Key") key: UUID,
               @RequestBody request: InPersonDraftRequest) = drafts.create(CurrentUser.from(jwt), key, request)
}

@RestController
@RequestMapping("/api/v1/client/possible-applications")
class PossibleApplicationController(private val drafts: InPersonDrafts) {
    @GetMapping
    @Operation(operationId = "listPossibleApplications", summary = "Получить возможные заявки своей компании")
    fun list(@AuthenticationPrincipal jwt: Jwt) = drafts.forClient(CurrentUser.from(jwt))

    @PostMapping("/{id}/accept")
    @Operation(operationId = "acceptPossibleApplication", summary = "Принять возможную заявку в свои черновики")
    fun accept(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = drafts.accept(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "declinePossibleApplication", summary = "Отклонить возможную заявку своей компании")
    fun decline(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = drafts.decline(CurrentUser.from(jwt), id)
}
