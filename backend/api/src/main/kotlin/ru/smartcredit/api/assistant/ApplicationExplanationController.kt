package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@Tag(name = "assistant")
class ApplicationExplanationController(private val service: ApplicationExplanationService) {
    @GetMapping("/api/v1/client/applications/{id}/explanation")
    @Operation(summary = "Объяснить статус и решение по заявке простыми словами")
    fun explain(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.explain(CurrentUser.from(jwt), id)

}
