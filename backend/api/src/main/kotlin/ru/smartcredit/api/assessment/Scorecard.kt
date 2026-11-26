package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.model.DocumentRevenue
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal
import java.math.RoundingMode

/** Всё, что известно о заявке и клиенте к моменту оценки. Сохраняется снимком вместе с результатом. */
data class AssessmentRequestData(
    val productCode: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val declaredRevenue: BigDecimal,
    val declaredProfit: BigDecimal?,
    val declaredMonthlyPayments: BigDecimal,
    val collateralValue: BigDecimal?,
)

data class AssessmentBusinessData(
    val companyKind: EntityKind,
    val companyStatus: EntityStatus?,
    val businessAgeMonths: Int,
    val okvedSection: Char?,
)

data class AssessmentExternalData(
    val taxpayer: TaxpayerData?,
    val statements: StatementsData?,
    val bki: BkiReportData?,
    val bkiAvailable: Boolean,
    val turnover: TurnoverData?,
)

data class AssessmentDocumentData(
    val documentsProvided: Boolean,
    val documentRevenue: DocumentRevenue? = null,
    val documentInnMismatch: Boolean = false,
)

data class AssessmentInput(
    @get:com.fasterxml.jackson.annotation.JsonIgnore val request: AssessmentRequestData,
    @get:com.fasterxml.jackson.annotation.JsonIgnore val business: AssessmentBusinessData,
    @get:com.fasterxml.jackson.annotation.JsonIgnore val external: AssessmentExternalData,
    @get:com.fasterxml.jackson.annotation.JsonIgnore val documents: AssessmentDocumentData,
) {
    constructor(
        productCode: String,
        amount: BigDecimal,
        termMonths: Int,
        declaredRevenue: BigDecimal,
        declaredProfit: BigDecimal?,
        declaredMonthlyPayments: BigDecimal,
        collateralValue: BigDecimal?,
        companyKind: EntityKind,
        companyStatus: EntityStatus?,
        businessAgeMonths: Int,
        okvedSection: Char?,
        taxpayer: TaxpayerData?,
        statements: StatementsData?,
        bki: BkiReportData?,
        bkiAvailable: Boolean,
        turnover: TurnoverData?,
        documentsProvided: Boolean,
        documentRevenue: DocumentRevenue? = null,
        documentInnMismatch: Boolean = false,
    ) : this(
        AssessmentRequestData(productCode, amount, termMonths, declaredRevenue, declaredProfit, declaredMonthlyPayments, collateralValue),
        AssessmentBusinessData(companyKind, companyStatus, businessAgeMonths, okvedSection),
        AssessmentExternalData(taxpayer, statements, bki, bkiAvailable, turnover),
        AssessmentDocumentData(documentsProvided, documentRevenue, documentInnMismatch),
    )

    fun copy(
        productCode: String = this.productCode,
        amount: BigDecimal = this.amount,
        termMonths: Int = this.termMonths,
        declaredRevenue: BigDecimal = this.declaredRevenue,
        declaredProfit: BigDecimal? = this.declaredProfit,
        declaredMonthlyPayments: BigDecimal = this.declaredMonthlyPayments,
        collateralValue: BigDecimal? = this.collateralValue,
        companyKind: EntityKind = this.companyKind,
        companyStatus: EntityStatus? = this.companyStatus,
        businessAgeMonths: Int = this.businessAgeMonths,
        okvedSection: Char? = this.okvedSection,
        taxpayer: TaxpayerData? = this.taxpayer,
        statements: StatementsData? = this.statements,
        bki: BkiReportData? = this.bki,
        bkiAvailable: Boolean = this.bkiAvailable,
        turnover: TurnoverData? = this.turnover,
        documentsProvided: Boolean = this.documentsProvided,
        documentRevenue: DocumentRevenue? = this.documentRevenue,
        documentInnMismatch: Boolean = this.documentInnMismatch,
    ): AssessmentInput = AssessmentInput(
        AssessmentRequestData(productCode, amount, termMonths, declaredRevenue, declaredProfit, declaredMonthlyPayments, collateralValue),
        AssessmentBusinessData(companyKind, companyStatus, businessAgeMonths, okvedSection),
        AssessmentExternalData(taxpayer, statements, bki, bkiAvailable, turnover),
        AssessmentDocumentData(documentsProvided, documentRevenue, documentInnMismatch),
    )

    val productCode: String get() = request.productCode
    val amount: BigDecimal get() = request.amount
    val termMonths: Int get() = request.termMonths
    val declaredRevenue: BigDecimal get() = request.declaredRevenue
    val declaredProfit: BigDecimal? get() = request.declaredProfit
    val declaredMonthlyPayments: BigDecimal get() = request.declaredMonthlyPayments
    val collateralValue: BigDecimal? get() = request.collateralValue
    val companyKind: EntityKind get() = business.companyKind
    val companyStatus: EntityStatus? get() = business.companyStatus
    val businessAgeMonths: Int get() = business.businessAgeMonths
    val okvedSection: Char? get() = business.okvedSection
    val taxpayer: TaxpayerData? get() = external.taxpayer
    val statements: StatementsData? get() = external.statements
    val bki: BkiReportData? get() = external.bki
    val bkiAvailable: Boolean get() = external.bkiAvailable
    val turnover: TurnoverData? get() = external.turnover
    val documentsProvided: Boolean get() = documents.documentsProvided
    val documentRevenue: DocumentRevenue? get() = documents.documentRevenue
    val documentInnMismatch: Boolean get() = documents.documentInnMismatch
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
            documentRevenue != null -> documentRevenue!!.source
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

    fun score(i: AssessmentInput, newMonthlyPayment: BigDecimal): ScoreResult {
        val business = ScorecardBusinessFactors(i)
        val financial = ScorecardFinancialFactors(i, newMonthlyPayment)
        val credit = ScorecardCreditFactors(i)
        val factors = buildList {
            add(business.businessAge())
            add(financial.debtLoadFactor())
            add(credit.creditHistory())
            add(credit.inquiries())
            add(financial.margin())
            add(business.taxDiscipline())
            add(business.industry())
            add(financial.amountToRevenue())
            financial.collateral()?.let { add(it) }
            add(business.bankRelationship())
            financial.discrepancy()?.let { add(it) }
        }
        val score = (BASE + factors.sumOf { it.points }).coerceIn(0, 1000)
        return ScoreResult(VERSION, score, Grade.of(score), factors, debtLoad(i, newMonthlyPayment))
    }

    fun debtLoad(i: AssessmentInput, newMonthlyPayment: BigDecimal): BigDecimal =
        ScorecardFinancialFactors(i, newMonthlyPayment).debtLoad()
}
