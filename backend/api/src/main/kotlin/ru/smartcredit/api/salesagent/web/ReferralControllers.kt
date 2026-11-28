package ru.smartcredit.api.salesagent.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.salesagent.ReferralPortfolioQuery
import ru.smartcredit.api.salesagent.Referrals
import ru.smartcredit.api.salesagent.ReferralTokenRequest
import java.util.UUID

@RestController
@RequestMapping("/api/v1/sales/referrals")
@Tag(name = "sales-referrals")
class SalesReferralController(private val referrals: Referrals, private val portfolio: ReferralPortfolioQuery) {
    @GetMapping
    @Operation(operationId = "listSalesReferrals", summary = "Этапы привлечения и вознаграждения агента")
    fun list(@AuthenticationPrincipal jwt: Jwt) = portfolio.list(CurrentUser.from(jwt))

    @PostMapping
    @Operation(operationId = "createSalesReferral", summary = "Создать персональное приглашение")
    fun create(@AuthenticationPrincipal jwt: Jwt, @RequestHeader("Idempotency-Key") requestId: UUID) =
        referrals.create(CurrentUser.from(jwt), requestId)
}

@RestController
@RequestMapping("/api/v1/client/referrals")
@Tag(name = "client-referrals")
class ClientReferralController(private val referrals: Referrals) {
    @PostMapping("/preview")
    @Operation(operationId = "previewSalesReferral", summary = "Проверить приглашение перед подтверждением")
    fun preview(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ReferralTokenRequest) =
        referrals.preview(CurrentUser.from(jwt), request.token)

    @PostMapping("/accept")
    @Operation(operationId = "acceptSalesReferral", summary = "Принять приглашение и открыть свой черновик")
    fun accept(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ReferralTokenRequest) =
        referrals.accept(CurrentUser.from(jwt), request.token)
}

@RestController
@RequestMapping("/api/v1/public/referrals")
@Tag(name = "public-referrals")
class PublicReferralController(private val referrals: Referrals) {
    @PostMapping("/preview")
    @SecurityRequirements
    @Operation(operationId = "previewPublicReferral", summary = "Показать имя пригласившего до входа")
    fun preview(@RequestBody request: ReferralTokenRequest) = referrals.publicPreview(request.token)
}
