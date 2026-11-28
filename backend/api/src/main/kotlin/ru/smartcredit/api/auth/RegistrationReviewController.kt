package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser.Companion.from
import java.util.UUID

@RestController
@RequestMapping("/api/v1/auth/registration-requests")
@Tag(name = "auth")
class RegistrationApplicantStatusController(private val applications: RegistrationApplicationService) {
    @PostMapping("/{id}/status")
    @Operation(summary = "Получить статус заявки по одноразовому токену наблюдения", security = [])
    fun status(@PathVariable id: UUID, @RequestBody request: RegistrationStatusRequest): ResponseEntity<RegistrationStatusView> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.status(id, request.accessToken))
}

@RestController
@RequestMapping("/api/v1/bank/registration-requests")
@Tag(name = "bank")
class RegistrationReviewController(private val applications: RegistrationApplicationService) {
    @GetMapping
    @Operation(summary = "Очередь общих заявок на регистрацию")
    fun pending(): ResponseEntity<List<RegistrationReviewItem>> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.pendingForBank())

    @GetMapping("/{id}/passport/{page}")
    @Operation(summary = "Посмотреть фото страницы паспорта по заявке")
    fun passport(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable page: Int): ResponseEntity<ByteArray> {
        CurrentUser.from(jwt).also { if (!it.isEmployee) throw org.springframework.security.access.AccessDeniedException("Доступ запрещён") }
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .cacheControl(CacheControl.noStore().mustRevalidate())
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=passport-page-$page.jpg")
            .body(applications.passportPage(id, page))
    }

    @PostMapping("/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Одобрить или отклонить заявку на регистрацию")
    fun decide(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody decision: RegistrationDecisionRequest) =
        applications.decide(id, from(jwt), decision)
}
