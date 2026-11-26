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
class ClientApplicationListController(private val listQuery: ApplicationListQuery) {

    @GetMapping
    @Operation(operationId = "list", summary = "Заявки компании")
    fun list(@AuthenticationPrincipal jwt: Jwt) = listQuery.list(CurrentUser.from(jwt))
}
