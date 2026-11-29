package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.purchaseoptions.PurchaseOption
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
        val planned = raw.plannedOwnRub ?: return raw
        val original = raw.originalTotalRub ?: return raw
        val matching = raw.options.filter { option ->
            val included = option.items.associate { it.sku to it.quantity }
            (!preferences.keepFull || option.totalRub.compareTo(original) == 0) &&
                preferences.required.all { (sku, count) -> (included[sku] ?: 0) >= count } &&
                preferences.maxQuantities.all { (sku, count) -> (included[sku] ?: 0) <= count } &&
                preferences.omitted.none(included::containsKey)
        }
        val feasible = matching.filter { preferences.maxOwnRub == null || it.ownFundsRub <= preferences.maxOwnRub }
        if (feasible.isEmpty()) return raw.copy(options = emptyList(), advice = unavailable(matching, preferences))

        val baseline = feasible.sortedWith(compareBy<PurchaseOption> { it.extraOwnRub }.thenByDescending { it.totalRub })
        val ranked = model.rank(shortlist(baseline), original, planned, raw.itemRules).sortedBy { it.ownFundsRub > planned }
        // Include the complete order as a comparison and keep an affordable first choice.
        val whole = ranked.find { it.totalRub.compareTo(original) == 0 }
        val cards = if (whole != null && whole !in ranked.take(3)) ranked.take(2) + whole else ranked.take(3)
        return raw.copy(options = cards)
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

    internal fun reply(view: PurchaseOptionsView): String = view.advice ?: view.options.joinToString("\n\n") { option ->
        val composition = option.items.joinToString(", ") { "${it.name} × ${it.quantity}" }
        "${option.title}. Состав: $composition. Заказ на ${rub(option.totalRub)}, свои средства ${rub(option.ownFundsRub)}. ${option.reason}"
    }.ifEmpty { "Условия предложения изменились. Откройте актуальный расчёт заказа." }
}
