package ru.smartcredit.api.purchaseoptions

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.checkout.AdjustmentRole
import ru.smartcredit.api.checkout.OrderLine

class PurchaseCombinationsTest {
    private fun line(sku: String, price: Int, count: Int = 1) = OrderLine(sku, sku, price.toBigDecimal(), count)

    @Test
    fun `different optional items can be deferred independently while required and unknown work remains`() {
        val lines = listOf(line("press", 12), line("custom-work", 1), line("extras", 4), line("support", 2))
        val rules = mapOf("press" to PurchaseItemRule(AdjustmentRole.PLEDGED),
            "extras" to PurchaseItemRule(AdjustmentRole.OPTIONAL), "support" to PurchaseItemRule(AdjustmentRole.OPTIONAL))
        val variants = PurchaseCombinations.candidates(lines, 11.toBigDecimal(), 4.toBigDecimal(), true, rules)
        assertThat(variants.map { it.totalRub.toInt() }).containsExactly(15, 13, 17, 19)
        assertThat(variants).allMatch { it.items.containsAll(lines.take(2)) }
        assertThat(variants.map { it.id }.distinct()).hasSize(4)
        val dependent = rules + ("custom-work" to PurchaseItemRule(AdjustmentRole.FIXED, setOf("extras")))
        assertThat(PurchaseCombinations.candidates(lines, 11.toBigDecimal(), 4.toBigDecimal(), true, dependent))
            .allMatch { option -> option.items.any { it.sku == "extras" } }
    }

    @Test
    fun `candidate distinguishes a reduced quantity from an entirely deferred item`() {
        val press = line("press", 12)
        val modules = line("module", 4, 3)
        val tools = line("tooling", 2, 2)
        val original = listOf(press, modules, tools)
        val rules = original.associate { it.sku to PurchaseItemRule(
            if (it.sku == "press") AdjustmentRole.PLEDGED else AdjustmentRole.OPTIONAL) }
        val variants = PurchaseCombinations.candidates(original, 12.toBigDecimal(), 4.toBigDecimal(), true, rules)
        val partial = variants.single { it.items == listOf(press, modules.copy(quantity = 1)) }
        assertThat(partial.deferredItems).containsExactly(modules.copy(quantity = 2), tools)
        assertThat(variants.single { it.items == original }.deferredItems).isEmpty()
    }

    @Test
    fun `unknown legacy purchase and inadequately secured or different bank product keep full composition`() {
        val lines = listOf(line("machine", 10), line("extra", 5))
        val rules = mapOf("machine" to PurchaseItemRule(AdjustmentRole.PLEDGED), "extra" to PurchaseItemRule(AdjustmentRole.OPTIONAL))
        for ((principal, equipment, policy) in listOf(Triple(11, true, rules), Triple(9, false, rules), Triple(9, true, emptyMap()))) {
            assertThat(PurchaseCombinations.candidates(lines, principal.toBigDecimal(), 1.toBigDecimal(), equipment, policy))
                .singleElement().satisfies({ assertThat(it.items).isEqualTo(lines) })
        }
    }

    @Test
    fun `large catalogue keeps a bounded set and both extreme purchases`() {
        val lines = listOf(line("fixed", 25)) + (1..10).map { line("extra-$it", it, 5) }
        val rules = lines.associate { it.sku to PurchaseItemRule(if (it.sku == "fixed") AdjustmentRole.PLEDGED else AdjustmentRole.OPTIONAL) }
        val variants = PurchaseCombinations.candidates(lines, 20.toBigDecimal(), 35.toBigDecimal(), true, rules)
        assertThat(variants.size).isLessThanOrEqualTo(64)
        assertThat(variants.map { it.items }).contains(lines.take(1), lines)
    }
}
