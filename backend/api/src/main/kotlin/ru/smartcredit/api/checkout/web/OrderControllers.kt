package ru.smartcredit.api.checkout.web

import ru.smartcredit.api.checkout.OrderSelection
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.salesagent.ReferralTokenRequest
import java.util.UUID

@RestController
@RequestMapping("/api/v1/public")
@SecurityRequirements
class StoreCheckoutController(private val orders: OrderCheckout) {
    @GetMapping("/shop/catalog")
    @Operation(operationId = "getStoreCatalog", summary = "Комплекты и цены магазина")
    fun catalog() = orders.catalog()

    @PostMapping("/shop/orders")
    @Operation(operationId = "createStoreOrder", summary = "Сохранить заказ из корзины")
    fun create(@RequestHeader("Idempotency-Key") key: UUID, @RequestBody selection: OrderSelection) =
        orders.fromStore(key, selection)

    @PostMapping("/orders/preview")
    @Operation(operationId = "previewPurchaseOrder", summary = "Открыть коммерческое предложение по ссылке")
    fun preview(@RequestBody request: ReferralTokenRequest) = orders.preview(request.token)
}

data class ConfirmOrderPaymentRequest(val compositionVersion: Long)

@RestController
@RequestMapping("/api/v1/sales/orders")
class AgentOrderController(private val orders: OrderCheckout) {
    @PostMapping
    @Operation(operationId = "createAgentOrder", summary = "Подготовить заказ покупателю")
    fun create(@AuthenticationPrincipal jwt: Jwt, @RequestHeader("Idempotency-Key") key: UUID, @RequestBody selection: OrderSelection) =
        orders.fromAgent(CurrentUser.from(jwt), key, selection)

    @GetMapping
    @Operation(operationId = "listAgentOrders", summary = "Заказы покупателя у этого агента")
    fun list(@AuthenticationPrincipal jwt: Jwt) = orders.list(CurrentUser.from(jwt))

    @PostMapping("/{id}/invitation")
    @Operation(operationId = "restoreOrderInvitation", summary = "Повторно открыть приглашение по заказу")
    fun invitation(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = orders.invitation(CurrentUser.from(jwt), id)

    @PostMapping("/{id}/payment-confirmation")
    @Operation(operationId = "confirmOrderPayment", summary = "Подтвердить фактическое получение оплаты по заказу")
    fun confirm(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID,
                @RequestBody(required = false) request: ConfirmOrderPaymentRequest?) =
        orders.confirmPayment(CurrentUser.from(jwt), id, request?.compositionVersion)
}

@RestController
@RequestMapping("/api/v1/client/applications")
class ApplicationOrderController(private val orders: OrderCheckout) {
    @GetMapping("/{id}/order")
    @Operation(operationId = "getApplicationOrder", summary = "Вернуться из своей заявки к оплате заказа")
    fun forApplication(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = orders.forApplication(CurrentUser.from(jwt), id)
}
