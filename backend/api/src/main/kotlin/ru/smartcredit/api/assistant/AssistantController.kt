package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@RestController
@Tag(name = "assistant")
class AssistantController(private val service: AssistantService) {
    @PostMapping("/api/v1/client/assistant/parse")
    @Operation(summary = "Разобрать задачу клиента, описанную своими словами: цель, сумма, срок")
    fun parse(@RequestBody request: ParseRequest) = service.parse(request.text)

}
