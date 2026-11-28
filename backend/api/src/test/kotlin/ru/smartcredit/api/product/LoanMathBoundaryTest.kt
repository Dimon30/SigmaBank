package ru.smartcredit.api.product

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class LoanMathBoundaryTest {
    @Test
    fun `нулевая ставка не создаёт проценты и делит платёж на срок`() {
        val amount = BigDecimal("100.00")
        assertThat(LoanMath.annuityPayment(amount, BigDecimal.ZERO, 3)).isEqualByComparingTo("33.33")
        assertThat(LoanMath.monthlyInterest(amount, BigDecimal.ZERO)).isEqualByComparingTo("0.00")
        assertThat(LoanMath.maxAmountForPayment(BigDecimal("33.33"), BigDecimal.ZERO, 3))
            .isEqualByComparingTo("99")

        val rows = LoanMath.schedule(amount, BigDecimal.ZERO, 3, LocalDate.of(2024, 1, 31))
        assertThat(rows.map { it.date }).containsExactly(
            LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 31), LocalDate.of(2024, 4, 30),
        )
        assertThat(rows.map { it.payment }).containsExactly(
            BigDecimal("33.33"), BigDecimal("33.33"), BigDecimal("33.34"),
        )
        assertThat(rows.last().balance).isEqualByComparingTo("0")
    }

    @Test
    fun `один месяц погашает весь долг с округлёнными процентами`() {
        val rows = LoanMath.schedule(BigDecimal("100.00"), BigDecimal("12"), 1, LocalDate.of(2024, 12, 31))
        assertThat(rows).hasSize(1)
        assertThat(rows.single().interest).isEqualByComparingTo("1.00")
        assertThat(rows.single().principal).isEqualByComparingTo("100.00")
        assertThat(rows.single().payment).isEqualByComparingTo("101.00")
        assertThat(rows.single().balance).isEqualByComparingTo("0")
        assertThat(rows.single().date).isEqualTo(LocalDate.of(2025, 1, 31))
    }

    @Test
    fun `оба расчёта отклоняют неположительный срок`() {
        for (months in listOf(0, -1)) {
            assertThatThrownBy { LoanMath.annuityPayment(BigDecimal.ONE, BigDecimal("12"), months) }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("Срок должен быть положительным")
            assertThatThrownBy { LoanMath.maxAmountForPayment(BigDecimal.ONE, BigDecimal.ZERO, months) }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("Срок должен быть положительным")
            assertThatThrownBy { LoanMath.maxAmountForPayment(BigDecimal.ONE, BigDecimal("12"), months) }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("Срок должен быть положительным")
        }
    }
}
