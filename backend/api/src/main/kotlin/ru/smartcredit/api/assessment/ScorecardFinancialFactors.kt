package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.ScorecardFactor.create as f
import ru.smartcredit.api.assessment.ScorecardFactor.percent as pct
import java.math.BigDecimal
import java.math.RoundingMode

/** Независимые правила группы факторов; значения и порядок факторов задаёт Scorecard. */
internal object ScorecardFinancialFactors {
    fun debtLoadFactor(load: BigDecimal) = when {
        load <= BigDecimal("0.10") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), 40, "Платежи по кредитам — до 10% выручки")
        load <= BigDecimal("0.20") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), 10, "Платежи по кредитам — до 20% выручки")
        load <= BigDecimal("0.35") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), -30, "Платежи по кредитам — заметная часть выручки")
        else -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), -80, "Платежи по кредитам — больше трети выручки")
    }


    fun margin(i: AssessmentInput): Factor {
        val profit = i.profitForMargin ?: return f("MARGIN", "Рентабельность", "нет данных", 0, "Прибыль не указана")
        val revenue = i.statements?.revenue ?: i.declaredRevenue
        if (revenue.signum() <= 0) return f("MARGIN", "Рентабельность", "нет данных", 0, "Нет данных о выручке")
        val m = profit.divide(revenue, 4, RoundingMode.HALF_UP)
        val source = if (i.statements?.netProfit != null) " (ГИР БО, стр. 2400/2110)" else ""
        return when {
            m < BigDecimal.ZERO -> f("MARGIN", "Рентабельность", pct(m) + source, -80, "Бизнес убыточен")
            m < BigDecimal("0.03") -> f("MARGIN", "Рентабельность", pct(m) + source, -20, "Низкая рентабельность")
            m < BigDecimal("0.08") -> f("MARGIN", "Рентабельность", pct(m) + source, 10, "Умеренная рентабельность")
            else -> f("MARGIN", "Рентабельность", pct(m) + source, 30, "Высокая рентабельность")
        }
    }


    fun amountToRevenue(i: AssessmentInput): Factor {
        val revenue = i.revenueForLoad
        if (revenue.signum() <= 0) return f("AMOUNT_TO_REVENUE", "Сумма к выручке", "нет данных", -50, "Нет данных о выручке")
        val r = i.amount.divide(revenue, 4, RoundingMode.HALF_UP)
        return when {
            r <= BigDecimal("0.15") -> f("AMOUNT_TO_REVENUE", "Сумма к выручке", pct(r), 10, "Сумма небольшая относительно выручки")
            r <= BigDecimal("0.30") -> f("AMOUNT_TO_REVENUE", "Сумма к выручке", pct(r), 0, "Сумма соразмерна выручке")
            r <= BigDecimal("0.50") -> f("AMOUNT_TO_REVENUE", "Сумма к выручке", pct(r), -20, "Сумма большая относительно выручки")
            else -> f("AMOUNT_TO_REVENUE", "Сумма к выручке", pct(r), -50, "Сумма больше половины годовой выручки")
        }
    }


    fun collateral(value: BigDecimal, amount: BigDecimal) =
        if (value >= amount) f("COLLATERAL", "Залог", "покрывает сумму кредита", 20, "Залог полностью покрывает кредит")
        else f("COLLATERAL", "Залог", "частичный", 10, "Залог частично покрывает кредит")


    fun discrepancy(d: BigDecimal, source: String?) = when {
        d <= BigDecimal("0.15") -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", 10, "Заявленная выручка совпадает с данными: $source")
        d <= BigDecimal("0.30") -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", -10, "Небольшое расхождение с данными: $source")
        else -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", -30, "Заявленная выручка заметно расходится с данными: $source")
    }
}
