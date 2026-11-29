package ru.smartcredit.api.purchaseoptions.web

import io.swagger.v3.oas.annotations.Operation
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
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
        return rankedView(user, id, purchases.raw(user, id))
    }

    @PostMapping("/applications/{id}/purchase-options/selection")
    @Operation(operationId = "selectPurchaseOption", summary = "Подтвердить состав заказа и собственный взнос")
    fun select(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID,
               @RequestHeader("Idempotency-Key") key: UUID, @RequestBody request: PurchaseSelectionRequest): PurchaseOptionsView {
        val user = CurrentUser.from(jwt)
        val saved = purchases.select(user, id, key, request)
        return rankedView(user, id, saved, selectionSaved = true)
    }

    private fun rankedView(user: CurrentUser, id: UUID, initial: PurchaseOptionsView, selectionSaved: Boolean = false): PurchaseOptionsView {
        var current = initial
        repeat(2) {
            if (!current.available) return current
            val ranked = advisor.rank(user, id, current)
            val fresh = purchases.raw(user, id)
            if (fresh.revision == current.revision) {
                // The agreed invoice stays visible even if new preferences exclude it from recommendations.
                val agreed = fresh.options.find { it.id == fresh.selectedId }
                return if (agreed == null || ranked.options.any { it.id == agreed.id }) ranked
                    else ranked.copy(options = ranked.options + agreed)
            }
            current = fresh
        }
        if (!current.available) return current
        val message = "Условия подбора изменились. Обновите комплектации."
        // The selection transaction already committed. Return the current invoice without stale candidates.
        if (selectionSaved) return current.copy(options = current.options.filter { it.id == current.selectedId }, canSelect = false, advice = message)
        throw ConflictException("PURCHASE_OPTIONS_CHANGED", message)
    }
}
