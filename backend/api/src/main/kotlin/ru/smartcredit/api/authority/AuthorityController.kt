package ru.smartcredit.api.authority

import io.swagger.v3.oas.annotations.Operation
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@RestController
@RequestMapping("/api/v1/bank/company-authorities")
class AuthorityController(private val reviews: AuthorityReviews) {
    @GetMapping
    @Operation(operationId = "listCompanyAuthorityReviews", summary = "Проверки полномочий назначенного руководителя")
    fun list(
        @AuthenticationPrincipal jwt: Jwt, @RequestParam(defaultValue = "PENDING") status: AuthorityStatus,
        @RequestParam(defaultValue = "0") page: Int,
    ) = reviews.list(CurrentUser.from(jwt), status, page)

    @PostMapping("/{id}/decision")
    @Operation(operationId = "decideCompanyAuthority", summary = "Зафиксировать подтверждение или отзыв полномочий представителя")
    fun decide(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody decision: AuthorityDecision) =
        reviews.decide(CurrentUser.from(jwt), id, decision)
}
