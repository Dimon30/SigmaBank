package ru.smartcredit.api.checkout.usecase

import ru.smartcredit.api.application.ClientApplicationVisibility
import ru.smartcredit.api.checkout.ApplicationOrder
import ru.smartcredit.api.checkout.EquipmentStore
import ru.smartcredit.api.checkout.OrderInvitation
import ru.smartcredit.api.checkout.OrderRepository
import ru.smartcredit.api.checkout.OrderSelection
import ru.smartcredit.api.checkout.OrderSource
import ru.smartcredit.api.checkout.PurchaseOrder
import ru.smartcredit.api.checkout.SelectedSku
import ru.smartcredit.api.checkout.StoreCatalog
import ru.smartcredit.api.config.AppProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.salesagent.ReferralAccess
import ru.smartcredit.api.salesagent.ReferralTokens
import ru.smartcredit.api.salesagent.ReferralIssuer
import java.util.UUID

@Service
class OrderCheckout internal constructor(
    private val orders: OrderRepository,
    private val properties: AppProperties,
    private val visibility: ClientApplicationVisibility,
    private val users: UserRepository,
    private val access: ReferralAccess,
    private val issuer: ReferralIssuer,
) {
    fun catalog(): StoreCatalog = EquipmentStore.catalog

    @Transactional
    fun fromStore(key: UUID, selection: OrderSelection): OrderInvitation {
        if (!properties.demoMode) throw NotFoundException("Учебный магазин недоступен")
        // The storefront belongs to the configured demo merchant. No caller-supplied agent id or price.
        val merchant = users.findByLogin(EquipmentStore.agentLogin)?.takeIf { it.demoOrder != null }
            ?: throw NotFoundException("Магазин недоступен")
        return create(CurrentUser(merchant.id, merchant.role, merchant.companyId, merchant.fullName),
            key, selection, OrderSource.SHOP, EquipmentStore.merchant)
    }

    @Transactional
    fun fromAgent(agent: CurrentUser, key: UUID, selection: OrderSelection): OrderInvitation {
        val name = if (users.findByLogin(EquipmentStore.agentLogin)?.id == agent.id) EquipmentStore.merchant else agent.name
        return create(agent, key, selection, OrderSource.AGENT, name)
    }

    private fun create(agent: CurrentUser, key: UUID, selection: OrderSelection, source: OrderSource, merchant: String): OrderInvitation {
        val lines = EquipmentStore.resolve(selection)
        val invitation = issuer.issue(agent, key, "order/${source.name}")
        orders.save(invitation.id, source, merchant, lines)
        val order = requireNotNull(orders.byReferral(invitation.id))
        if (order.items.map { SelectedSku(it.sku, it.quantity) } != lines.map { SelectedSku(it.sku, it.quantity) }) {
            throw ConflictException("ORDER_CHANGED", "Этот запрос уже создал другой заказ. Для нового комплекта начните новый заказ")
        }
        return OrderInvitation(invitation.token, order)
    }

    fun preview(token: String): PurchaseOrder {
        if (!ReferralTokens.valid(token)) throw NotFoundException("Заказ недоступен")
        return orders.byTokenHash(ReferralTokens.hash(token))
    }

    fun list(agent: CurrentUser): List<PurchaseOrder> {
        access.agentProgram(agent)
        return orders.agentOrders(agent.id)
    }

    @Transactional(readOnly = true)
    fun invitation(agent: CurrentUser, id: UUID): OrderInvitation {
        access.agentProgram(agent)
        val token = ReferralTokens.issue(orders.ownedTokenSeed(agent.id, id), id)
        return OrderInvitation(token, requireNotNull(orders.byReferral(id)))
    }

    @Transactional
    fun confirmPayment(agent: CurrentUser, id: UUID, expectedVersion: Long? = null): PurchaseOrder {
        access.agentProgram(agent)
        orders.confirmPayment(agent.id, id, expectedVersion)
        return requireNotNull(orders.agreedOrder(id))
    }

    @Transactional(readOnly = true)
    fun forApplication(client: CurrentUser, id: UUID): ApplicationOrder {
        access.client(client)
        visibility.requireVisible(client, id)
        return orders.byApplication(id, client.id, client.requireCompany())
    }
}
