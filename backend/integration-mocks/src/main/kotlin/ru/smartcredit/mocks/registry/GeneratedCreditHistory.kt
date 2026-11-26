package ru.smartcredit.mocks.registry

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Random

internal object GeneratedCreditHistory {
    fun history(rnd: Random, revenue: BigDecimal): CreditHistory {
        val count = rnd.nextInt(4)
        val roll = rnd.nextInt(100)
        val worst = when {
            roll < 80 -> 0
            roll < 92 -> 1 + rnd.nextInt(29)
            roll < 97 -> 30 + rnd.nextInt(60)
            else -> 90 + rnd.nextInt(60)
        }
        val obligations = (0 until count).map { i ->
            val amount = revenue.multiply(BigDecimal.valueOf(0.05 + rnd.nextDouble() * 0.25)).setScale(-4, RoundingMode.HALF_UP)
            val term = listOf(12, 24, 36, 48)[rnd.nextInt(4)]
            Obligation(
                kind = listOf("Кредит на пополнение оборотных средств", "Кредит на оборудование", "Лизинг", "Овердрафт")[rnd.nextInt(4)],
                creditor = "Банк ${"АБВГДЕЖЗИК"[rnd.nextInt(10)]}",
                amount = amount,
                openedAt = BASE_DATE.minusDays(60L + rnd.nextInt(700)),
                termMonths = term,
                outstanding = amount.multiply(BigDecimal.valueOf(0.2 + rnd.nextDouble() * 0.7)).setScale(0, RoundingMode.HALF_UP),
                monthlyPayment = amount.divide(BigDecimal(term), 0, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(1.1)).setScale(0, RoundingMode.HALF_UP),
                currentOverdue = if (i == 0 && worst >= 90) amount.multiply(BigDecimal.valueOf(0.1)).setScale(0, RoundingMode.HALF_UP) else BigDecimal.ZERO,
                worstOverdueDays = if (i == 0) worst else 0,
            )
        }
        return CreditHistory(obligations, rnd.nextInt(3), rnd.nextInt(6), if (worst > 30) 1 else 0)
    }

    private val BASE_DATE: LocalDate = LocalDate.of(2026, 1, 1)
}
