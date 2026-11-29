package ru.smartcredit.api.purchaseoptions.web

import io.swagger.v3.oas.annotations.Operation
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsQuery
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsView
import ru.smartcredit.api.purchaseoptions.PurchaseSelectionRequest
import ru.smartcredit.api.purchaseoptions.conversation.PurchaseOptionAdvisor
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client")
class PurchaseOptionsController(private val purchases: PurchaseOptionsQuery, private val advisor: PurchaseOptionAdvisor) {
    @GetMapping("/purchase-options")
    @Operation(operationId = "listSharedPurchases", summary = "Покупки компании, для которых доступны варианты или история")
    fun list(@AuthenticationPrincipal jwt: Jwt) = purchases.list(CurrentUser.from(jwt))

    @GetMapping("/applications/{id}/purchase-options")
    @Operation(operationId = "getPurchaseOptions", summary = "Подобрать комплектации после решения банка")
    fun options(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): PurchaseOptionsView {
        val user = CurrentUser.from(jwt)
        val initial = purchases.raw(user, id)
        if (!initial.available) return initial
        val ranked = advisor.rank(user, id, initial)
        val fresh = purchases.raw(user, id)
        return if (fresh.revision == initial.revision) ranked.copy(historyAvailable = fresh.historyAvailable) else fresh
    }

    @PostMapping("/applications/{id}/purchase-options/selection")
    @Operation(operationId = "selectPurchaseOption", summary = "Подтвердить состав заказа и собственный взнос")
    fun select(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID,
               @RequestHeader("Idempotency-Key") key: UUID, @RequestBody request: PurchaseSelectionRequest) =
        purchases.select(CurrentUser.from(jwt), id, key, request)
}
