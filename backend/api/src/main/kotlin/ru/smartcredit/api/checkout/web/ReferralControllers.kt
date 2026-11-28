package ru.smartcredit.api.checkout.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.checkout.usecase.AcceptReferralRequest
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.salesagent.ReferralTokenRequest

@RestController
@RequestMapping("/api/v1/client/referrals")
@Tag(name = "client-referrals")
class ClientReferralController(private val referrals: OrderReferralFlow) {
    @PostMapping("/preview")
    @Operation(operationId = "previewSalesReferral", summary = "Проверить приглашение перед подтверждением")
    fun preview(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ReferralTokenRequest) =
        referrals.preview(CurrentUser.from(jwt), request.token)

    @PostMapping("/accept")
    @Operation(operationId = "acceptSalesReferral", summary = "Принять приглашение и открыть свой черновик")
    fun accept(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: AcceptReferralRequest) =
        referrals.accept(CurrentUser.from(jwt), request.token, request.ownFundsRub, request.termMonths)
}

@RestController
@RequestMapping("/api/v1/public/referrals")
@Tag(name = "public-referrals")
class PublicReferralController(private val referrals: OrderReferralFlow) {
    @PostMapping("/preview")
    @SecurityRequirements
    @Operation(operationId = "previewPublicReferral", summary = "Показать имя пригласившего до входа")
    fun preview(@RequestBody request: ReferralTokenRequest) = referrals.publicPreview(request.token)
}
