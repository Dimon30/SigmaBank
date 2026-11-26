package ru.smartcredit.api.product

import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate

@Service
class ProductCalculator {
    fun calculate(product: Product, amount: BigDecimal, termMonths: Int): CalculationResult {
        val rate = product.baseRate
        return when (product.repayment) {
            Repayment.ANNUITY -> {
                val payment = LoanMath.annuityPayment(amount, rate, termMonths)
                val schedule = LoanMath.schedule(amount, rate, termMonths, LocalDate.now())
                val total = schedule.sumOf { it.payment }
                CalculationResult(
                    product.code, amount, termMonths, rate, product.repayment, payment, total, total - amount,
                    "Расчёт по базовой ставке. Итоговая ставка зависит от оценки заявки.", schedule,
                )
            }
            Repayment.INTEREST_ONLY -> {
                val interest = LoanMath.monthlyInterest(amount, rate)
                CalculationResult(
                    product.code, amount, termMonths, rate, product.repayment, interest,
                    amount + interest.multiply(BigDecimal(termMonths)), interest.multiply(BigDecimal(termMonths)),
                    "Проценты начисляются только на использованную часть лимита. " +
                        "Показан платёж при полном использовании лимита весь месяц.",
                    emptyList(),
                )
            }
        }
    }

}
