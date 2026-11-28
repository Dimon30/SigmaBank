package ru.smartcredit.api.application.web

import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.InfoResponseRequest
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.application.usecase.ApplicationService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications")
@Tag(name = "client-applications", description = "Заявки клиента: черновик, автосохранение, отправка, статус")
class ClientApplicationCommandsController(private val service: ApplicationService) {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "create", summary = "Создать или идемпотентно восстановить черновик заявки")
    fun create(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: CreateDraftRequest,
        @RequestHeader(value = "Idempotency-Key", required = false) idempotencyKey: String?,
    ) = service.createDraft(CurrentUser.from(jwt), request, idempotencyKey)

    @PatchMapping("/{id}")
    @Operation(operationId = "update", summary = "Автосохранение черновика. If-Match — версия заявки (оптимистичная блокировка)")
    fun update(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @Parameter(description = "Текущая версия заявки") @RequestHeader("If-Match") ifMatch: String,
        @RequestBody request: UpdateDraftRequest,
    ): ApplicationView {
        val version = ifMatch.trim('"', ' ').toLongOrNull()
            ?: throw BadRequestException("BAD_VERSION", "If-Match должен содержать версию заявки")
        return service.updateDraft(CurrentUser.from(jwt), id, version, request)
    }

    @PostMapping("/{id}/submit")
    @Operation(operationId = "submit", summary = "Отправить заявку в банк. Idempotency-Key защищает от повторной отправки")
    fun submit(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestHeader(name = "If-Match", required = false) ifMatch: String?,
    ): ApplicationView {
        val version = ifMatch?.let {
            it.trim('"', ' ').toLongOrNull() ?: throw BadRequestException("BAD_VERSION", "If-Match должен содержать версию заявки")
        }
        return service.submit(CurrentUser.from(jwt), id, idempotencyKey, version)
    }

    @PostMapping("/{id}/offer/accept")
    @Operation(operationId = "acceptOffer", summary = "Принять предложение банка (одобрение или контрпредложение)")
    fun acceptOffer(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
    ) = service.acceptOffer(CurrentUser.from(jwt), id, idempotencyKey)

    @PostMapping("/{id}/offer/decline")
    @Operation(operationId = "declineOffer", summary = "Отказаться от предложения банка")
    fun declineOffer(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.declineOffer(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/info-response")
    @Operation(operationId = "answer", summary = "Ответить на запрос банка — заявка вернётся на проверку")
    fun answer(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: InfoResponseRequest) =
        service.answerInfoRequest(CurrentUser.from(jwt), id, request.answer)

    @PostMapping("/{id}/cancel")
    @Operation(operationId = "cancel", summary = "Отозвать заявку до решения")
    fun cancel(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.cancel(CurrentUser.from(jwt), id)
}
