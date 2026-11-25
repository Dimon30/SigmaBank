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
            add(ScorecardBusinessFactors.businessAge(i.businessAgeMonths))
            val load = debtLoad(i, newMonthlyPayment)
            add(ScorecardFinancialFactors.debtLoadFactor(load))
            add(ScorecardCreditFactors.creditHistory(i))
            add(ScorecardCreditFactors.inquiries(i))
            add(ScorecardFinancialFactors.margin(i))
            add(ScorecardBusinessFactors.taxDiscipline(i))
            add(ScorecardBusinessFactors.industry(i.okvedSection))
            add(ScorecardFinancialFactors.amountToRevenue(i))
            i.collateralValue?.takeIf { it > BigDecimal.ZERO }?.let { add(ScorecardFinancialFactors.collateral(it, i.amount)) }
            add(ScorecardBusinessFactors.bankRelationship(i))
            i.revenueDiscrepancy?.let { add(ScorecardFinancialFactors.discrepancy(it, i.verifiedRevenueSource)) }
        }
        val score = (BASE + factors.sumOf { it.points }).coerceIn(0, 1000)
        return ScoreResult(VERSION, score, Grade.of(score), factors, debtLoad(i, newMonthlyPayment))
    }

    fun debtLoad(i: AssessmentInput, newMonthlyPayment: BigDecimal): BigDecimal {
        val monthlyRevenue = i.revenueForLoad.divide(BigDecimal(12), MC)
        if (monthlyRevenue.signum() <= 0) return BigDecimal.ONE
        return i.existingMonthlyPayments.add(newMonthlyPayment).divide(monthlyRevenue, 4, RoundingMode.HALF_UP)
    }

}
