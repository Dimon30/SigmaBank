package ru.smartcredit.mocks.registry

import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved
import ru.smartcredit.fns.TaxpayerId
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Random
import java.util.zip.CRC32

internal data class CompanySeed(val inn: String, val rnd: Random, val kind: EntityKind, val region: String,
    val registered: LocalDate, val activity: Activity, val employees: Int, val revenue: BigDecimal, val netProfit: BigDecimal)
internal data class GeneratedFinance(val taxpayer: TaxpayerInfo, val financials: Financials?, val creditHistory: CreditHistory, val monthlyTurnover: BigDecimal?)
internal object CompanyGenerationSeed {
    fun create(inn: String): CompanySeed {
        val rnd = Random(CRC32().apply { update(inn.toByteArray()) }.value)
        val kind = TaxpayerId.kindOf(inn)!!
        val region = inn.take(2)
        // Опорная дата фиксирована, чтобы сведения не «плыли» со временем
        val registered = BASE_DATE.minusDays(400L + rnd.nextInt(4_000))
        val okved = Okved.all[rnd.nextInt(Okved.all.size)]
        val activity = Activity(okved.code, okved.name)
        val employees = 1 + (rnd.nextDouble().let { it * it } * 120).toInt()
        val revenue = mln(employees * (1.2 + rnd.nextDouble() * 2.8))
        val margin = 0.02 + rnd.nextDouble() * 0.12
        val netProfit = revenue.multiply(BigDecimal.valueOf(margin)).setScale(0, RoundingMode.HALF_UP)

        return CompanySeed(inn, rnd, kind, region, registered, activity, employees, revenue, netProfit)
    }
    private fun mln(value: Double) = BigDecimal.valueOf(value * 1_000_000).setScale(-4, RoundingMode.HALF_UP).setScale(0)

    private val BASE_DATE: LocalDate = LocalDate.of(2026, 1, 1)
}
