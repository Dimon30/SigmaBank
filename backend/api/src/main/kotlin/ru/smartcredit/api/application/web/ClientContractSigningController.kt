package ru.smartcredit.api.application.web

import ru.smartcredit.api.application.SignRequest
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.application.query.ApplicationView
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
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications")
@Tag(name = "client-applications", description = "Заявки клиента: черновик, автосохранение, отправка, статус")
class ClientContractSigningController(private val contracts: ru.smartcredit.api.contract.signing.ContractSigningService, private val queries: ApplicationQueryService, private val runtime: ru.smartcredit.api.runtime.RuntimeRole) {

    @io.swagger.v3.oas.annotations.responses.ApiResponses(value = [io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200"), io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202")])
    @PostMapping("/{id}/sign")
    @Operation(operationId = "sign", summary = "Подписать договор простой электронной подписью: ключ — пароль от кабинета (63-ФЗ, ст. 9)")
    fun sign(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody request: SignRequest,
    ): org.springframework.http.ResponseEntity<ApplicationView> {
        val user = CurrentUser.from(jwt)
        contracts.sign(user, id, request.password, idempotencyKey)
        return org.springframework.http.ResponseEntity.status(if (runtime.asynchronous) 202 else 200).body(queries.view(user, id))
    }
}
