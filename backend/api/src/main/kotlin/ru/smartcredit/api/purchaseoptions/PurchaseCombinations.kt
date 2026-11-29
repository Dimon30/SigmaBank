package ru.smartcredit.api.purchaseoptions

import ru.smartcredit.api.checkout.AdjustmentRole
import ru.smartcredit.api.checkout.OrderLine
import java.math.BigDecimal
import java.security.MessageDigest

/** Bank policy for the demo equipment catalogue: keep every pledged machine and its installation.
 * Only accessories can be deferred, and only when the retained machines cover the approved principal.
 * The offer's amount, rate, term and expiry are unchanged for every candidate.
 */
internal object PurchaseCombinations {
    fun candidates(
        original: List<OrderLine>, principal: BigDecimal, planned: BigDecimal, equipmentOffer: Boolean,
        rules: Map<String, PurchaseItemRule>,
    ): List<PurchaseOption> {
        val pledged = original.filter { rules[it.sku]?.adjustmentRole == AdjustmentRole.PLEDGED }
        val accessory = original.filter { rules[it.sku]?.adjustmentRole == AdjustmentRole.OPTIONAL }
        val collateralValue = pledged.sumOf { it.unitPriceRub * it.quantity.toBigDecimal() }
        val revisable = equipmentOffer && pledged.isNotEmpty() && accessory.isNotEmpty() &&
            collateralValue >= principal
        val variants = if (revisable) combinations(original, accessory, principal + planned) else listOf(original)
        return variants.mapNotNull { items ->
            val skus = items.mapTo(hashSetOf()) { it.sku }
            if (items != original && items.any { !skus.containsAll(rules[it.sku]?.requiresSkus.orEmpty()) }) return@mapNotNull null
            val total = total(items)
            if (total < principal) return@mapNotNull null
            val own = total - principal
            val extra = (own - planned).max(BigDecimal.ZERO)
            val full = items == original
            val title = if (full) "Сохранить весь заказ" else items.joinToString(", ") { "${it.name} × ${it.quantity}" }
            val reason = when {
                full -> "Сохраняются все согласованные позиции."
                extra.signum() == 0 -> "Сохраняются обязательные позиции. Взнос укладывается в запланированную сумму."
                else -> "Сохраняются обязательные позиции, часть дополнительных позиций можно отложить."
            }
            val key = items.sortedBy { it.sku }.joinToString("|") { "${it.sku}:${it.quantity}" }
            PurchaseOption(fingerprint(key), title, reason, items, total, own, extra, deferredItems(original, items))
        }.sortedWith(compareBy<PurchaseOption> { it.extraOwnRub }.thenByDescending { it.totalRub })
    }

    fun deferredItems(original: List<OrderLine>, retained: List<OrderLine>): List<OrderLine> {
        val kept = retained.associate { it.sku to it.quantity }
        return original.mapNotNull { line ->
            val removed = line.quantity - (kept[line.sku] ?: 0)
            if (removed > 0) line.copy(quantity = removed) else null
        }
    }

    private fun total(items: List<OrderLine>) = items.sumOf { it.unitPriceRub * it.quantity.toBigDecimal() }

    private fun combinations(original: List<OrderLine>, optional: List<OrderLine>, budget: BigDecimal): List<List<OrderLine>> {
        var variants = listOf(original)
        for (accessory in optional) {
            val next = variants.flatMap { items ->
                (0..accessory.quantity).map { keep ->
                    items.mapNotNull { line ->
                        when {
                            line.sku != accessory.sku -> line
                            keep == 0 -> null
                            else -> line.copy(quantity = keep)
                        }
                    }
                }
            }
            // Bound intermediate work for larger catalogues. Always keep both extremes as well as
            // mixtures nearest the buyer's budget; the unchanged cart must stay available.
            variants = if (next.size <= MAX_CANDIDATES) next else {
                val byCost = next.sortedBy(::total)
                (next.sortedBy { (total(it) - budget).abs() }.take(MAX_CANDIDATES - 2) +
                    listOf(byCost.first(), byCost.last())).distinct()
            }
        }
        return variants
    }

    private const val MAX_CANDIDATES = 64

    fun fingerprint(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
