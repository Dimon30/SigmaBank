package ru.smartcredit.api.purchaseoptions

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.authority.CompanyAuthority
import ru.smartcredit.api.checkout.AdjustmentRole
import ru.smartcredit.api.checkout.EquipmentStore
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal
import java.util.UUID

@Service
class PurchaseOptionsQuery internal constructor(
    private val store: PurchaseContextRepository,
    private val authority: CompanyAuthority,
) {
    @Transactional(readOnly = true)
    fun list(user: CurrentUser): List<SharedPurchase> =
        if (authority.isConfirmed(user)) store.list(user.requireCompany()) else emptyList()

    @Transactional(readOnly = true)
    fun raw(user: CurrentUser, id: UUID): PurchaseOptionsView {
        val company = confirmedCompany(user)
        return view(user, store.load(id, company) ?: throw missing())
    }

    /** The same authority, offer and order locks protect both financial selection and chat updates. */
    @Transactional(propagation = Propagation.MANDATORY)
    fun lockForConversation(user: CurrentUser, id: UUID): PurchaseOptionsView = view(user, lockedContext(user, id))

    private fun lockedContext(user: CurrentUser, id: UUID): PurchaseContext {
        val company = confirmedCompany(user)
        store.lock(id, company)
        return store.load(id, company) ?: throw missing()
    }

    @Transactional
    fun select(user: CurrentUser, id: UUID, key: UUID, request: PurchaseSelectionRequest): PurchaseOptionsView {
        val ctx = lockedContext(user, id)
        if (ctx.applicantId != user.id) throw missing()
        if (ctx.mode == PurchaseOptionsMode.SELF_FUNDED) {
            throw ConflictException("PURCHASE_OPTIONS_CHANGED", "Расчёт за собственные средства доступен только для сравнения.")
        }
        val current = view(user, ctx)
        store.replay(id, key)?.let { previous ->
            if (previous != request) throw ConflictException("REQUEST_CHANGED", "Этим запросом уже подтверждён другой выбор.")
            return current
        }
        if (!current.canSelect || current.revision != request.revision) throw changed()
        val chosen = current.options.singleOrNull { it.id == request.optionId } ?: throw changed()
        store.record(id, user.id, key, request.revision, ctx, chosen)
        return view(user, requireNotNull(store.load(id, user.requireCompany())))
    }

    private fun view(user: CurrentUser, ctx: PurchaseContext): PurchaseOptionsView {
        val cash = ctx.mode == PurchaseOptionsMode.SELF_FUNDED
        val principal = if (cash) BigDecimal.ZERO else ctx.principal
        if (!ctx.eligible || principal == null) {
            val agreedCreditOption = ctx.agreed.takeUnless { cash }
            return PurchaseOptionsView(selectedId = agreedCreditOption?.id, options = listOfNotNull(agreedCreditOption),
                historyAvailable = ctx.latestTurn != null, mode = ctx.mode)
        }
        val catalog = EquipmentStore.catalog.items.associateBy { it.sku }
        val rules = ctx.lines.associate { line ->
            val item = catalog[line.sku]
            line.sku to PurchaseItemRule(item?.adjustmentRole ?: AdjustmentRole.FIXED, item?.requiresSkus.orEmpty())
        }
        // A price, catalogue rule or offer term can become stale independently of the application version.
        val evidence = if (cash) listOf(ctx.mode, ctx.orderId, ctx.applicationVersion, ctx.selectionVersion,
            ctx.lines, ctx.total, ctx.planned, rules) else listOf(ctx.orderId, ctx.applicationVersion, ctx.offerId, ctx.selectionVersion,
            ctx.lines, ctx.total, ctx.planned, ctx.principal, ctx.offerTerms, ctx.equipmentOffer, rules)
        val termsRevision = PurchaseCombinations.fingerprint(evidence.joinToString("|"))
        // A newly agreed budget invalidates open selection cards while previous chat answers still refer to the same bank terms.
        val revision = ctx.latestTurn?.let { PurchaseCombinations.fingerprint("$termsRevision|$it") } ?: termsRevision
        val options = PurchaseCombinations.candidates(ctx.lines, principal, ctx.planned, cash || ctx.equipmentOffer, rules)
        return PurchaseOptionsView(true, revision, principal.takeUnless { cash }, ctx.planned, ctx.total, options,
            selectedId = ctx.selectedId.takeUnless { cash }, canSelect = !cash && ctx.applicantId == user.id,
            historyAvailable = ctx.latestTurn != null, itemRules = rules, termsRevision = termsRevision, mode = ctx.mode)
    }

    private fun confirmedCompany(user: CurrentUser): UUID {
        if (user.role != Role.CLIENT) throw missing()
        val active = if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) authority.isConfirmed(user)
            else authority.isConfirmedForUpdate(user)
        return user.companyId?.takeIf { active } ?: throw missing()
    }

    private fun missing() = NotFoundException("Подбор для этой заявки недоступен")
    private fun changed() = ConflictException("PURCHASE_OPTIONS_CHANGED", "Условия изменились. Проверьте комплектации ещё раз.")
}
