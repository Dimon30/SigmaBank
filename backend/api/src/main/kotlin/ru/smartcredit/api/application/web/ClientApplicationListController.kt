package ru.smartcredit.api.application.web

import ru.smartcredit.api.application.query.ApplicationListQuery
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser

@RestController
@RequestMapping("/api/v1/client/applications")
@Tag(name = "client-applications", description = "Заявки клиента: черновик, автосохранение, отправка, статус")
class ClientApplicationListController(private val listQuery: ApplicationListQuery) {

    @GetMapping
    @Operation(operationId = "list", summary = "Заявки компании")
    fun list(@AuthenticationPrincipal jwt: Jwt) = listQuery.list(CurrentUser.from(jwt))
}
