package ru.smartcredit.api.product

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

data class ScheduleRow(
    val month: Int,
    val date: LocalDate,
    val payment: BigDecimal,
    val principal: BigDecimal,
    val interest: BigDecimal,
    val balance: BigDecimal,
)

/** Кредитная арифметика: аннуитет, график, обратный расчёт суммы по платежу. */
object LoanMath {
    private val MC = MathContext.DECIMAL64
    private val TWELVE_HUNDRED = BigDecimal(1200)

    private fun monthlyRate(annualPercent: BigDecimal) = annualPercent.divide(TWELVE_HUNDRED, MC)

    /** Ежемесячный аннуитетный платёж, рубли с копейками. */
    fun annuityPayment(amount: BigDecimal, annualPercent: BigDecimal, months: Int): BigDecimal {
        require(months > 0) { "Срок должен быть положительным" }
        val r = monthlyRate(annualPercent)
        if (r.signum() == 0) return amount.divide(BigDecimal(months), 2, RoundingMode.HALF_UP)
        val factor = BigDecimal.ONE.add(r).pow(months, MC)
        return amount.multiply(r, MC).multiply(factor, MC)
            .divide(factor.subtract(BigDecimal.ONE), MC)
            .setScale(2, RoundingMode.HALF_UP)
    }

    /** Проценты за месяц при полном использовании лимита (овердрафт). */
    fun monthlyInterest(amount: BigDecimal, annualPercent: BigDecimal): BigDecimal =
        amount.multiply(monthlyRate(annualPercent), MC).setScale(2, RoundingMode.HALF_UP)

    /** Максимальная сумма, которую можно обслуживать платежом [payment] на срок [months]. */
    fun maxAmountForPayment(payment: BigDecimal, annualPercent: BigDecimal, months: Int): BigDecimal {
        require(months > 0) { "Срок должен быть положительным" }
        val r = monthlyRate(annualPercent)
        if (r.signum() == 0) return payment.multiply(BigDecimal(months)).setScale(0, RoundingMode.DOWN)
        val discount = BigDecimal.ONE.subtract(BigDecimal.ONE.divide(BigDecimal.ONE.add(r).pow(months, MC), MC))
        return payment.multiply(discount, MC).divide(r, MC).setScale(0, RoundingMode.DOWN)
    }

    fun schedule(amount: BigDecimal, annualPercent: BigDecimal, months: Int, start: LocalDate): List<ScheduleRow> {
        val r = monthlyRate(annualPercent)
        val payment = annuityPayment(amount, annualPercent, months)
        var balance = amount
        return (1..months).map { month ->
            val interest = balance.multiply(r, MC).setScale(2, RoundingMode.HALF_UP)
            val principal = if (month == months) balance else payment.subtract(interest)
            balance = balance.subtract(principal)
            ScheduleRow(month, start.plusMonths(month.toLong()), principal.add(interest), principal, interest, balance.max(BigDecimal.ZERO))
        }
    }
}
