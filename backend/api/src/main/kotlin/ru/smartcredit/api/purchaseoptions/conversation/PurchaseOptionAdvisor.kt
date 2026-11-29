package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.purchaseoptions.PurchaseOption
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsMode
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsView
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

internal fun rub(value: BigDecimal) = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).format(value) + " ₽"

@Component
class PurchaseOptionAdvisor internal constructor(private val store: ConversationStore, private val model: PurchaseRankingModel) {
    fun rank(user: CurrentUser, applicationId: UUID, raw: PurchaseOptionsView): PurchaseOptionsView {
        if (!raw.available || raw.options.isEmpty()) return raw
        val key = ConversationKey(user.requireCompany(), applicationId)
        val priorities = store.last(key)?.body?.priorities ?: PurchasePriorities()
        return recommend(raw, priorities)
    }

    internal fun recommend(raw: PurchaseOptionsView, preferences: PurchasePriorities): PurchaseOptionsView {
        val cash = raw.mode == PurchaseOptionsMode.SELF_FUNDED
        val planned = (if (cash) preferences.maxOwnRub ?: raw.plannedOwnRub else raw.plannedOwnRub) ?: return raw
        val original = raw.originalTotalRub ?: return raw
        val candidates = if (cash) raw.options.map { option ->
            option.copy(extraOwnRub = (option.ownFundsRub - planned).max(BigDecimal.ZERO),
                reason = if (option.deferredItems.isEmpty()) "Все позиции исходного заказа."
                    else "Отложенные позиции можно обсудить с продавцом.")
        } else raw.options
        val matching = candidates.filter { option ->
            val included = option.items.associate { it.sku to it.quantity }
            (!preferences.keepFull || option.totalRub.compareTo(original) == 0) &&
                preferences.required.all { (sku, count) -> (included[sku] ?: 0) >= count } &&
                preferences.maxQuantities.all { (sku, count) -> (included[sku] ?: 0) <= count } &&
                preferences.omitted.none(included::containsKey)
        }
        val feasible = matching.filter { preferences.maxOwnRub == null || it.ownFundsRub <= preferences.maxOwnRub }
        if (feasible.isEmpty()) return raw.copy(options = emptyList(), plannedOwnRub = planned, advice = unavailable(matching, preferences))

        val baseline = feasible.sortedWith(compareBy<PurchaseOption> { it.extraOwnRub }.thenByDescending { it.totalRub })
        val modelOrder = model.rank(shortlist(baseline), original, planned, raw.itemRules).sortedBy { it.ownFundsRub > planned }
        val cheapest = baseline.minBy { it.ownFundsRub }
        val shortage = cash && cheapest.ownFundsRub > planned
        val ranked = if (shortage) listOf(cheapest) + modelOrder.filterNot { it.id == cheapest.id } else modelOrder
        // Include the complete order as a comparison and keep an affordable first choice.
        val whole = ranked.find { it.totalRub.compareTo(original) == 0 }
        val cards = if (whole != null && whole !in ranked.take(3)) ranked.take(2) + whole else ranked.take(3)
        val advice = if (shortage) "При бюджете ${rub(planned)} ни один из этих вариантов не укладывается в сумму. " +
            "Для самого доступного состава не хватает ${rub(cheapest.ownFundsRub - planned)}." else null
        return raw.copy(options = cards, plannedOwnRub = planned, advice = advice)
    }

    /** Keep candidate input bounded for models, with the extremes and intermediate price levels represented. */
    private fun shortlist(candidates: List<PurchaseOption>): List<PurchaseOption> {
        if (candidates.size <= 8) return candidates
        return (0..7).map { step -> candidates[(candidates.lastIndex * step) / 7] }
    }

    private fun unavailable(matching: List<PurchaseOption>, priorities: PurchasePriorities): String {
        val minimum = matching.minOfOrNull { it.ownFundsRub }
        val ceiling = priorities.maxOwnRub
        if (minimum != null && ceiling != null && minimum > ceiling) {
            return "Для выбранных позиций нужно минимум ${rub(minimum)} своих средств. " +
                "До этой суммы не хватает ${rub(minimum - ceiling)}. Можно изменить предел взноса или уточнить состав у продавца."
        }
        return "С текущими условиями среди позиций заказа нет подходящей комплектации. " +
            "Уточните, какую позицию можно отложить, или запросите другой состав у продавца."
    }

    internal fun reply(view: PurchaseOptionsView): String {
        val cards = view.options.map { option ->
            val composition = option.items.joinToString(", ") { "${it.name} × ${it.quantity}" }
            if (view.mode == PurchaseOptionsMode.SELF_FUNDED) {
                val balance = if (option.extraOwnRub.signum() > 0) "До этой суммы не хватает ${rub(option.extraOwnRub)}."
                    else "Стоимость укладывается в ваш бюджет."
                "${option.title}. Состав: $composition. Цена за свои средства ${rub(option.totalRub)}. $balance"
            } else "${option.title}. Состав: $composition. Заказ на ${rub(option.totalRub)}, свои средства ${rub(option.ownFundsRub)}. ${option.reason}"
        }
        return (listOfNotNull(view.advice) + cards).joinToString("\n\n")
            .ifEmpty { "Условия предложения изменились. Откройте актуальный расчёт заказа." }
    }
}
