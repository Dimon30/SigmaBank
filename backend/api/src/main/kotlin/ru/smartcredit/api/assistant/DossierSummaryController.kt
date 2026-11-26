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
class DossierSummaryController(private val service: DossierSummaryService) {
    @GetMapping("/api/v1/bank/applications/{id}/summary")
    @Operation(summary = "Саммари досье для аналитика: главное, риски, сильные стороны, вопросы клиенту")
    fun summary(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.summary(CurrentUser.from(jwt), id)}
