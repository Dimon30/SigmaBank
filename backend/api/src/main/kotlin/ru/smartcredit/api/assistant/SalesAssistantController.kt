package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@RequestMapping("/api/v1/sales/applications/{id}/assistant")
@Tag(name = "sales-assistant", description = "Помощь агенту продаж в выбранной заявке")
class SalesAssistantController(private val service: SalesAssistantService) {
    @PostMapping("/proposal")
    @Operation(summary = "Подготовить изменения для проверки агентом")
    fun propose(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: ParseRequest) =
        service.proposal(CurrentUser.from(jwt), id, request.text)

    @GetMapping("/status")
    @Operation(summary = "Показать этап заявки и следующее действие")
    fun status(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = service.status(CurrentUser.from(jwt), id)
}
