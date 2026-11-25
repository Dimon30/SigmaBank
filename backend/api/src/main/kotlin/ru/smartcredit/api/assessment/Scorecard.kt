package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.model.DocumentRevenue
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Всё, что известно о заявке и клиенте к моменту оценки. Сохраняется снимком вместе с результатом. */
data class AssessmentInput(
    val productCode: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val declaredRevenue: BigDecimal,
    val declaredProfit: BigDecimal?,
    val declaredMonthlyPayments: BigDecimal,
    val collateralValue: BigDecimal?,
    val companyKind: EntityKind,
    val companyStatus: EntityStatus?,
    val businessAgeMonths: Int,
    val okvedSection: Char?,
    val taxpayer: TaxpayerData?,
    val statements: StatementsData?,
    val bki: BkiReportData?,
    val bkiAvailable: Boolean,
    val turnover: TurnoverData?,
    /** Клиент ответил на запрос документов (reason_code DOCUMENTS_REQUIRED). */
    val documentsProvided: Boolean,
    /** Выручка из распознанного документа клиента с его ИНН, в годовом выражении. */
    val documentRevenue: DocumentRevenue? = null,
    /** Среди приложенных документов есть выписанный на другой ИНН. */
    val documentInnMismatch: Boolean = false,
) {
    private val turnoverRevenue: BigDecimal?
        get() = turnover?.takeIf { it.isClient && it.months >= 6 }?.averageMonthlyCredit?.multiply(BigDecimal(12))

    /**
     * Подтверждённая годовая выручка: ГИР БО (стр. 2110) → обороты по счёту в банке × 12 → документ клиента
     * (ОФР, стр. 2110, или декларация по УСН, стр. 113). «Прозрачный бизнес» не публикует доходы ИП,
     * поэтому ИП без счёта в банке подтверждают выручку документом.
     */
    val verifiedRevenue: BigDecimal?
        get() = statements?.revenue ?: turnoverRevenue ?: documentRevenue?.amount

    val verifiedRevenueSource: String?
        get() = when {
            statements?.revenue != null -> "ГИР БО, стр. 2110"
            turnoverRevenue != null -> "обороты по счёту в банке"
            documentRevenue != null -> documentRevenue.source
            else -> null
        }

    /** Для расчёта нагрузки — подтверждённая выручка, иначе заявленная. */
    val revenueForLoad: BigDecimal get() = verifiedRevenue ?: declaredRevenue

    /** Текущие платежи по кредитам: максимум из БКИ и заявленного клиентом. */
    val existingMonthlyPayments: BigDecimal
        get() = (bki?.summary?.monthlyPayments ?: BigDecimal.ZERO).max(declaredMonthlyPayments)

    /** Расхождение заявленной выручки с подтверждённой, доля (0.3 = 30%). */
    val revenueDiscrepancy: BigDecimal?
        get() = verifiedRevenue?.takeIf { it > BigDecimal.ZERO }?.let {
            declaredRevenue.subtract(it).abs().divide(it, 4, RoundingMode.HALF_UP)
        }

    val profitForMargin: BigDecimal? get() = statements?.netProfit ?: declaredProfit
}

enum class Impact { POSITIVE, NEGATIVE, NEUTRAL }

/** Вклад фактора в балл — с объяснением для аналитика и клиента. */
data class Factor(
    val code: String,
    val title: String,
    val value: String,
    val points: Int,
    val impact: Impact,
    val explanation: String,
)

/** Грейд риска; категория качества — по мотивам Положения Банка России № 590-П (иллюстрация, не расчёт резервов). */
enum class Grade(val minScore: Int, val ratePremium: BigDecimal, val pd: BigDecimal, val qualityCategory: String) {
    A(700, BigDecimal("0.0"), BigDecimal("0.015"), "I — стандартная"),
    B(620, BigDecimal("1.5"), BigDecimal("0.030"), "II — нестандартная"),
    C(540, BigDecimal("3.0"), BigDecimal("0.060"), "II — нестандартная"),
    D(460, BigDecimal("5.0"), BigDecimal("0.120"), "III — сомнительная"),
    E(0, BigDecimal("8.0"), BigDecimal("0.250"), "IV — проблемная");

    companion object {
        fun of(score: Int): Grade = entries.first { score >= it.minScore }
    }
}

data class ScoreResult(
    val modelVersion: String,
    val score: Int,
    val grade: Grade,
    val factors: List<Factor>,
    /** Долговая нагрузка с новым платежом по базовой ставке продукта, доля от среднемесячной выручки. */
    val debtLoad: BigDecimal,
)

/**
 * Балльная карта: каждому значимому признаку — понятный вклад в итоговый балл (по мотивам кейса, стр. 14).
 * Скоринг даёт оценку риска; решение принимает отдельная кредитная политика.
 */
object Scorecard {
    const val VERSION = "scorecard-v1"
    private const val BASE = 600
    private val MC = MathContext.DECIMAL64

    fun score(i: AssessmentInput, newMonthlyPayment: BigDecimal): ScoreResult {
        val factors = buildList {
            add(businessAge(i.businessAgeMonths))
            val load = debtLoad(i, newMonthlyPayment)
            add(debtLoadFactor(load))
            add(creditHistory(i))
            add(inquiries(i))
            add(margin(i))
            add(taxDiscipline(i))
            add(industry(i.okvedSection))
            add(amountToRevenue(i))
            i.collateralValue?.takeIf { it > BigDecimal.ZERO }?.let { add(collateral(it, i.amount)) }
            add(bankRelationship(i))
            i.revenueDiscrepancy?.let { add(discrepancy(it, i.verifiedRevenueSource)) }
        }
        val score = (BASE + factors.sumOf { it.points }).coerceIn(0, 1000)
        return ScoreResult(VERSION, score, Grade.of(score), factors, debtLoad(i, newMonthlyPayment))
    }

    fun debtLoad(i: AssessmentInput, newMonthlyPayment: BigDecimal): BigDecimal {
        val monthlyRevenue = i.revenueForLoad.divide(BigDecimal(12), MC)
        if (monthlyRevenue.signum() <= 0) return BigDecimal.ONE
        return i.existingMonthlyPayments.add(newMonthlyPayment).divide(monthlyRevenue, 4, RoundingMode.HALF_UP)
    }

    private fun f(code: String, title: String, value: String, points: Int, explanation: String) =
        Factor(code, title, value, points, if (points > 0) Impact.POSITIVE else if (points < 0) Impact.NEGATIVE else Impact.NEUTRAL, explanation)

    private fun pct(x: BigDecimal) = "${x.multiply(BigDecimal(100)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}%"

    private fun businessAge(months: Int) = when {
        months < 12 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", -60, "Бизнесу меньше года — риск выше")
        months < 24 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", -20, "Бизнес работает 1–2 года")
        months < 36 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 10, "Бизнес работает больше 2 лет")
        months < 60 -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 30, "Бизнес работает больше 3 лет")
        else -> f("BUSINESS_AGE", "Срок работы бизнеса", "$months мес.", 50, "Бизнес работает больше 5 лет")
    }

    private fun debtLoadFactor(load: BigDecimal) = when {
        load <= BigDecimal("0.10") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), 40, "Платежи по кредитам — до 10% выручки")
        load <= BigDecimal("0.20") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), 10, "Платежи по кредитам — до 20% выручки")
        load <= BigDecimal("0.35") -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), -30, "Платежи по кредитам — заметная часть выручки")
        else -> f("DEBT_LOAD", "Долговая нагрузка", pct(load), -80, "Платежи по кредитам — больше трети выручки")
    }

    private fun creditHistory(i: AssessmentInput): Factor {
        val bki = i.bki ?: return f("CREDIT_HISTORY", "Кредитная история", "нет данных", 0,
            if (i.bkiAvailable) "Кредитная история не найдена" else "Бюро кредитных историй не ответило")
        if (bki.obligations.isEmpty()) return f("CREDIT_HISTORY", "Кредитная история", "нет кредитов", -10, "Кредитов раньше не было — истории для оценки нет")
        val worst = bki.summary.worstOverdueDays24m
        return when {
            worst == 0 -> f("CREDIT_HISTORY", "Кредитная история", "без просрочек", 40, "Все платежи за 2 года — вовремя")
            worst < 30 -> f("CREDIT_HISTORY", "Кредитная история", "просрочка до 30 дней", -20, "Были небольшие просрочки за 2 года")
            worst < 90 -> f("CREDIT_HISTORY", "Кредитная история", "просрочка 30–89 дней", -80, "Были значительные просрочки за 2 года")
            else -> f("CREDIT_HISTORY", "Кредитная история", "просрочка 90+ дней", -150, "Просрочка больше 90 дней за 2 года")
        }
    }

    private fun inquiries(i: AssessmentInput): Factor {
        val bki = i.bki ?: return f("INQUIRIES", "Обращения за кредитами", "нет данных", 0, "Нет данных бюро")
        val n = bki.inquiries30d
        val points = when {
            n >= 4 -> -30
            n >= 2 -> -10
            else -> 0
        } - (if (bki.rejections180d >= 2) 20 else 0)
        val note = if (points < 0) "Частые обращения за кредитами в последнее время" else "Обращений за кредитами немного"
        return f("INQUIRIES", "Обращения за кредитами", "$n за 30 дней, отказов за 180 дней: ${bki.rejections180d}", points, note)
    }

    private fun margin(i: AssessmentInput): Factor {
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

    private fun taxDiscipline(i: AssessmentInput): Factor {
        val t = i.taxpayer ?: return f("TAX", "Налоговая дисциплина", "нет данных", 0, "Нет сведений ФНС")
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

    private fun industry(section: Char?): Factor {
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

    private fun amountToRevenue(i: AssessmentInput): Factor {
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

    private fun collateral(value: BigDecimal, amount: BigDecimal) =
        if (value >= amount) f("COLLATERAL", "Залог", "покрывает сумму кредита", 20, "Залог полностью покрывает кредит")
        else f("COLLATERAL", "Залог", "частичный", 10, "Залог частично покрывает кредит")

    private fun bankRelationship(i: AssessmentInput): Factor {
        val t = i.turnover
        return if (t?.isClient == true) f("BANK_CLIENT", "Клиент банка", "обороты по счёту за ${t.months} мес.", 15, "Банк видит обороты по расчётному счёту")
        else f("BANK_CLIENT", "Клиент банка", "нет счёта в банке", 0, "Оборотов по счёту в банке нет")
    }

    private fun discrepancy(d: BigDecimal, source: String?) = when {
        d <= BigDecimal("0.15") -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", 10, "Заявленная выручка совпадает с данными: $source")
        d <= BigDecimal("0.30") -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", -10, "Небольшое расхождение с данными: $source")
        else -> f("DISCREPANCY", "Сверка выручки", "расхождение ${pct(d)}", -30, "Заявленная выручка заметно расходится с данными: $source")
    }
}
