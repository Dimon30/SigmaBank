package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.ScorecardFactor.create as f
import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import java.math.BigDecimal
import java.math.RoundingMode

/** Факторы бизнеса для одного неизменяемого снимка оценки. */
internal class ScorecardBusinessFactors(private val input: AssessmentInput) {
    fun businessAge(): Factor {
        val months = input.businessAgeMonths
        return when {
            months < 12 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", -60, "Бизнесу меньше года — риск выше")
            months < 24 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", -20, "Бизнес работает 1–2 года")
            months < 36 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 10, "Бизнес работает больше 2 лет")
            months < 60 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 30, "Бизнес работает больше 3 лет")
            else -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 50, "Бизнес работает больше 5 лет")
        }
    }

    fun taxDiscipline(): Factor {
        val t = input.taxpayer ?: return f("TAX", "Налоговая дисциплина", "нет данных", 0, "Нет сведений ФНС")
        var points = 0
        val notes = mutableListOf<String>()
        if (t.arrears > BigDecimal.ZERO) { points -= 50; notes += "есть недоимка" }
        if (t.taxOffencesCount > 0) { points -= 10; notes += "есть налоговые правонарушения" }
        if (t.massAddress) { points -= 40; notes += "массовый адрес" }
        if (t.massHead) { points -= 40; notes += "массовый руководитель" }
        if (t.unreliableInfo) { points -= 40; notes += "недостоверные сведения в ЕГРЮЛ" }
        return if (notes.isEmpty()) f("TAX", "Налоговая дисциплина", "без замечаний", 10, "Нет недоимки и признаков риска по данным ФНС")
        else f("TAX", "Налоговая дисциплина", notes.joinToString(", "), points, "По данным ФНС: ${notes.joinToString(", ")}")
    }

    fun industry(): Factor {
        val section = input.okvedSection
        val (points, note) = when (section) {
            'F' -> -20 to "Строительство — отрасль с повышенным риском"
            'I' -> -15 to "Общепит и гостиницы — отрасль с повышенным риском"
            'H' -> -10 to "Транспорт — отрасль с умеренным риском"
            'G' -> -5 to "Торговля — отрасль с умеренным риском"
            'C' -> 5 to "Производство — отрасль с устойчивым спросом"
            'J' -> 10 to "IT — отрасль с низким риском"
            'M' -> 5 to "Профессиональные услуги — отрасль с низким риском"
            else -> 0 to "Отраслевой риск средний"
        }
        return f("INDUSTRY", "Отрасль (ОКВЭД)", section?.let { "раздел $it" } ?: "нет данных", points, note)
    }

    fun bankRelationship(): Factor {
        val t = input.turnover
        return if (t?.isClient == true) f("BANK_CLIENT", "Клиент банка", "обороты по счёту за ${t.months} мес.", 15, "Банк видит обороты по расчётному счёту")
        else f("BANK_CLIENT", "Клиент банка", "нет счёта в банке", 0, "Оборотов по счёту в банке нет")
    }
}
