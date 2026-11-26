package ru.smartcredit.api.application.web

import ru.smartcredit.api.application.query.ApplicationQueryService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications")
@Tag(name = "client-applications", description = "Заявки клиента: черновик, автосохранение, отправка, статус")
class ClientApplicationDetailController(private val queries: ApplicationQueryService) {

    @GetMapping("/{id}")
    @Operation(operationId = "get", summary = "Заявка: статус простыми словами, прогресс, таймлайн")
    fun get(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = queries.view(CurrentUser.from(jwt), id)
}
