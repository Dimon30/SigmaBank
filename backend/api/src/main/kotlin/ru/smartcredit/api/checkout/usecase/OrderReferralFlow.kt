package ru.smartcredit.api.checkout.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.checkout.EquipmentStore
import ru.smartcredit.api.checkout.OrderRepository
import ru.smartcredit.api.checkout.PaymentStatus
import ru.smartcredit.api.salesagent.ReferralTokens
import ru.smartcredit.api.salesagent.Referrals
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.util.UUID

@Service
class OrderReferralFlow internal constructor(
    private val referrals: Referrals,
    private val orders: OrderRepository,
    private val products: ProductService,
) {
    @Transactional(readOnly = true)
    fun publicPreview(token: String): PublicReferralPreview {
        val inviter = referrals.publicPreview(token)
        val order = orders.byReferral(inviter.id)?.let { orders.byTokenHash(ReferralTokens.hash(token)) }
        return PublicReferralPreview(inviter.agentName, order)
    }

    @Transactional(readOnly = true)
    fun preview(client: CurrentUser, token: String): ReferralPreview {
        val invitation = referrals.preview(client, token)
        return ReferralPreview(invitation.agentName, invitation.program, invitation.expiresAt,
            invitation.applicationId, if (invitation.applicationId != null) orders.agreedOrder(invitation.id) else orders.byReferral(invitation.id))
    }

    fun accept(client: CurrentUser, token: String, ownFundsRub: BigDecimal? = null, termMonths: Int? = null) =
        referrals.accept(client, token) { referral -> prepare(referral, ownFundsRub, termMonths) }

    /** Called only under the referral lock in the acceptance transaction. Plain invitations keep the old blank draft. */
    private fun prepare(referral: UUID, ownFunds: BigDecimal?, term: Int?): CreateDraftRequest {
        val order = orders.byReferral(referral, lock = true) ?: return CreateDraftRequest()
        if (order.paymentStatus == PaymentStatus.PAID) {
            throw ConflictException("ORDER_PAID", "Магазин уже подтвердил оплату этого заказа")
        }
        if (ownFunds == null || ownFunds < BigDecimal.ZERO || ownFunds > order.totalRub || ownFunds.stripTrailingZeros().scale() > 2) {
            throw BadRequestException("BAD_CONTRIBUTION", "Проверьте сумму собственных средств")
        }
        val amount = order.totalRub - ownFunds
        val product = products.find(EquipmentStore.product)
        if (amount < product.minAmount || amount > product.maxAmount) {
            throw BadRequestException("BAD_AMOUNT", "Сумма кредита выходит за границы выбранного продукта")
        }
        if (term == null || term !in product.minTermMonths..product.maxTermMonths) {
            throw BadRequestException("BAD_TERM", "Выберите срок в пределах условий инвестиционного кредита")
        }
        orders.recordOwnFunds(referral, ownFunds)
        val contents = order.items.joinToString(", ") { "${it.name} × ${it.quantity}" }
        return CreateDraftRequest(product.code, amount, term, Purpose.EQUIPMENT, "Заказ ${order.number}: $contents")
    }
}
