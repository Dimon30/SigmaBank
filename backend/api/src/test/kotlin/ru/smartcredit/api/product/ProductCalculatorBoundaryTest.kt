package ru.smartcredit.api.product

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class ProductCalculatorBoundaryTest {
    private val calculator = ProductCalculator()

    @Test
    fun `овердрафт с нулевой ставкой возвращает только основной долг`() {
        val product = mockk<Product> {
            every { code } returns "OVERDRAFT"
            every { baseRate } returns BigDecimal.ZERO
            every { repayment } returns Repayment.INTEREST_ONLY
        }

        val result = calculator.calculate(product, BigDecimal("1000.00"), 3)

        assertThat(result.monthlyPayment).isEqualByComparingTo("0")
        assertThat(result.totalPayment).isEqualByComparingTo("1000.00")
        assertThat(result.overpayment).isEqualByComparingTo("0")
        assertThat(result.schedule).isEmpty()
    }

    @Test
    fun `аннуитет на один месяц согласует платёж график и переплату`() {
        val product = mockk<Product> {
            every { code } returns "EXPRESS"
            every { baseRate } returns BigDecimal("12")
            every { repayment } returns Repayment.ANNUITY
        }

        val result = calculator.calculate(product, BigDecimal("100.00"), 1)

        assertThat(result.monthlyPayment).isEqualByComparingTo("101.00")
        assertThat(result.totalPayment).isEqualByComparingTo("101.00")
        assertThat(result.overpayment).isEqualByComparingTo("1.00")
        assertThat(result.schedule).hasSize(1)
        assertThat(result.schedule.single().balance).isEqualByComparingTo("0")
    }
}
