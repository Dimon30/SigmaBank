package ru.smartcredit.api.application.web

import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.InfoResponseRequest
import ru.smartcredit.api.application.SignRequest
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.application.query.ApplicationListQuery
import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.application.usecase.ApplicationService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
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
class ClientApplicationController(
    private val service: ApplicationService,
    private val queries: ApplicationQueryService,
    private val listQuery: ApplicationListQuery,
    private val contracts: ru.smartcredit.api.contract.signing.ContractSigningService,
) {

    @GetMapping
    @Operation(summary = "Заявки компании")
    fun list(@AuthenticationPrincipal jwt: Jwt) = listQuery.list(CurrentUser.from(jwt))

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать черновик заявки (можно сразу с продуктом, суммой и сроком из подбора)")
    fun create(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: CreateDraftRequest) =
        service.createDraft(CurrentUser.from(jwt), request)

    @GetMapping("/{id}")
    @Operation(summary = "Заявка: статус простыми словами, прогресс, таймлайн")
    fun get(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = queries.view(CurrentUser.from(jwt), id)

    @PatchMapping("/{id}")
    @Operation(summary = "Автосохранение черновика. If-Match — версия заявки (оптимистичная блокировка)")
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
    @Operation(summary = "Отправить заявку в банк. Idempotency-Key защищает от повторной отправки")
    fun submit(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
    ) = service.submit(CurrentUser.from(jwt), id, idempotencyKey)

    @PostMapping("/{id}/offer/accept")
    @Operation(summary = "Принять предложение банка (одобрение или контрпредложение)")
    fun acceptOffer(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
    ) = service.acceptOffer(CurrentUser.from(jwt), id, idempotencyKey)

    @PostMapping("/{id}/offer/decline")
    @Operation(summary = "Отказаться от предложения банка")
    fun declineOffer(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.declineOffer(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/info-response")
    @Operation(summary = "Ответить на запрос банка — заявка вернётся на проверку")
    fun answer(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: InfoResponseRequest) =
        service.answerInfoRequest(CurrentUser.from(jwt), id, request.answer)

    @PostMapping("/{id}/sign")
    @Operation(summary = "Подписать договор простой электронной подписью: ключ — пароль от кабинета (63-ФЗ, ст. 9)")
    fun sign(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody request: SignRequest,
    ): ApplicationView {
        val user = CurrentUser.from(jwt)
        contracts.sign(user, id, request.password, idempotencyKey)
        return queries.view(user, id)
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Отозвать заявку до решения")
    fun cancel(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.cancel(CurrentUser.from(jwt), id)
}
