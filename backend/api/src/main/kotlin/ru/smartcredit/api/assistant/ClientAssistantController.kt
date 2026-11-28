package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/assistant")
@Tag(name = "client-draft-assistant", description = "Помощь клиенту в подготовке своего черновика")
class ClientAssistantController(private val service: ClientAssistantService) {
    @PostMapping("/proposal")
    @Operation(summary = "Предложить клиенту изменения в его черновике")
    fun propose(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: ParseRequest) =
        service.proposal(CurrentUser.from(jwt), id, request.text)
}
