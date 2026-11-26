package ru.smartcredit.mocks.registry

import ru.smartcredit.fns.EntityKind
import java.math.BigDecimal
import java.math.RoundingMode

internal object GeneratedCompanyFinance {
    fun create(seed: CompanySeed): GeneratedFinance {
        val rnd = seed.rnd
        val kind = seed.kind
        val employees = seed.employees
        val revenue = seed.revenue
        val netProfit = seed.netProfit
        val financials = if (kind == EntityKind.UL) {
            val assets = revenue.multiply(BigDecimal.valueOf(0.4 + rnd.nextDouble() * 0.6)).setScale(0, RoundingMode.HALF_UP)
            val borrowings = assets.multiply(BigDecimal.valueOf(rnd.nextDouble() * 0.5)).setScale(0, RoundingMode.HALF_UP)
            Financials(
                year = 2025, revenue = revenue,
                costOfSales = revenue.multiply(BigDecimal.valueOf(0.6 + rnd.nextDouble() * 0.25)).setScale(0, RoundingMode.HALF_UP),
                interestPayable = borrowings.multiply(BigDecimal.valueOf(0.17)).setScale(0, RoundingMode.HALF_UP),
                netProfit = netProfit, totalAssets = assets,
                equity = assets.subtract(borrowings).multiply(BigDecimal.valueOf(0.6)).setScale(0, RoundingMode.HALF_UP),
                longTermBorrowings = borrowings.multiply(BigDecimal.valueOf(0.6)).setScale(0, RoundingMode.HALF_UP),
                shortTermBorrowings = borrowings.multiply(BigDecimal.valueOf(0.4)).setScale(0, RoundingMode.HALF_UP),
                payables = assets.multiply(BigDecimal.valueOf(0.15)).setScale(0, RoundingMode.HALF_UP),
            )
        } else null

        val taxpayer = TaxpayerInfo(
                employees = employees,
                taxRegime = if (kind == EntityKind.IP || revenue < mln(200.0)) "УСН" else "ОСНО",
                incomeLastYear = revenue,
                expensesLastYear = revenue.subtract(netProfit),
                taxesPaidLastYear = revenue.multiply(BigDecimal.valueOf(0.04)).setScale(0, RoundingMode.HALF_UP),
                arrears = if (rnd.nextInt(100) < 7) BigDecimal(50_000 + rnd.nextInt(500_000)) else BigDecimal.ZERO,
                penalties = if (rnd.nextInt(100) < 10) 1 else 0,
                massAddress = rnd.nextInt(100) < 3,
            )
        val creditHistory = GeneratedCreditHistory.history(rnd, revenue)
        val monthlyTurnover = if (rnd.nextInt(100) < 60) revenue.divide(BigDecimal(15), 0, RoundingMode.HALF_UP) else null
        return GeneratedFinance(taxpayer, financials, creditHistory, monthlyTurnover)
    }
    private fun mln(value: Double) = BigDecimal.valueOf(value * 1_000_000).setScale(-4, RoundingMode.HALF_UP).setScale(0)

}
