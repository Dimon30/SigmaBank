package ru.smartcredit.api.product

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.UUID

class ProductDocumentsBoundaryTest {
    @Test
    fun `документы нужны только выше положительного порога`() {
        val product = product(BigDecimal("1000"), listOf("Баланс"))
        assertThat(product.documentsNeeded(BigDecimal("999.99"))).isEmpty()
        assertThat(product.documentsNeeded(BigDecimal("1000.00"))).isEmpty()
        assertThat(product.documentsNeeded(BigDecimal("1000.01"))).containsExactly("Баланс")
    }

    @Test
    fun `нулевой порог означает документы при любой сумме а пустой список всегда пуст`() {
        assertThat(product(BigDecimal.ZERO, listOf("Баланс")).documentsNeeded(BigDecimal.ONE))
            .containsExactly("Баланс")
        assertThat(product(BigDecimal.ZERO, emptyList()).documentsNeeded(BigDecimal.ONE)).isEmpty()
    }

    private fun product(threshold: BigDecimal, documents: List<String>) = Product(
        id = UUID.randomUUID(),
        code = "TEST",
        name = "Тестовый продукт",
        tagline = "",
        description = "",
        purposes = listOf(Purpose.WORKING_CAPITAL),
        minAmount = BigDecimal.ONE,
        maxAmount = BigDecimal("1000000"),
        minTermMonths = 1,
        maxTermMonths = 12,
        baseRate = BigDecimal("12"),
        collateral = Collateral.NONE,
        guaranteeRequired = false,
        minBusinessAgeMonths = 0,
        autoDecisionLimit = BigDecimal.ZERO,
        repayment = Repayment.ANNUITY,
        documentsThreshold = threshold,
        requiredDocuments = documents,
        advantages = emptyList(),
        sortOrder = 0,
    )
}
