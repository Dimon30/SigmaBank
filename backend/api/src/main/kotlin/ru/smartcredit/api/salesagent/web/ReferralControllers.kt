package ru.smartcredit.api.salesagent.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.salesagent.ReferralPortfolioQuery
import ru.smartcredit.api.salesagent.Referrals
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
