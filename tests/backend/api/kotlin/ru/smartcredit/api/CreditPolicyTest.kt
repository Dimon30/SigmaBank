package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Scorecard
import ru.smartcredit.api.assessment.ScoreResult
import ru.smartcredit.api.assessment.model.DocumentRevenue
import ru.smartcredit.api.integration.BkiObligationData
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.BkiSummaryData
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.Repayment
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Политика и скоринг на данных, повторяющих демо-персоны: каждая ведёт в свою ветку процесса. */
class CreditPolicyTest {

    private fun rub(v: Long) = BigDecimal.valueOf(v)

    private fun product(code: String, rate: String, min: Long, max: Long, minTerm: Int, maxTerm: Int, autoLimit: Long, docsFrom: Long, docs: Boolean) =
        Product(UUID.randomUUID(), code, code, "", "", Purpose.entries, rub(min), rub(max), minTerm, maxTerm, BigDecimal(rate),
            Collateral.NONE, false, 6, rub(autoLimit), Repayment.ANNUITY, rub(docsFrom),
            if (docs) listOf("Налоговая декларация или бухгалтерская отчётность") else emptyList(), emptyList(), 0)

    private val express = product("EXPRESS", "22.90", 300_000, 10_000_000, 3, 36, 10_000_000, 3_000_000, true)
    private val workingCapital = product("WORKING_CAPITAL", "20.50", 1_000_000, 30_000_000, 6, 24, 15_000_000, 0, true)
    private val investment = product("INVESTMENT", "18.90", 3_000_000, 150_000_000, 12, 84, 15_000_000, 0, true)

    private fun bki(monthly: Long, overdue: Long = 0, worst: Int = 0, inquiries: Int = 0) = BkiReportData(
        "r", LocalDate.now(), "inn", "name",
        if (monthly > 0) listOf(BkiObligationData("Кредит", "Банк", rub(monthly * 30), LocalDate.now().minusYears(1), 36,
            rub(monthly * 20), rub(monthly), rub(overdue), worst, "ACTIVE")) else emptyList(),
        BkiSummaryData(if (monthly > 0) 1 else 0, rub(monthly * 20), rub(monthly), rub(overdue), worst), inquiries, inquiries, 0,
    )

    private fun clean() = TaxpayerData("inn", 2025, 10, listOf("УСН"), null, null, rub(100_000), BigDecimal.ZERO, 0, false, false, false, "MICRO")

    private fun statements(revenue: Long, profit: Long) =
        StatementsData("inn", 2025, mapOf("1600" to rub(revenue / 2)), mapOf("2110" to rub(revenue), "2400" to rub(profit)))

    private fun input(
        product: Product, amount: Long, term: Int, revenue: Long, profit: Long?, payments: Long,
        kind: EntityKind = EntityKind.UL, age: Int = 60, section: Char = 'C', bki: BkiReportData? = bki(payments),
        bkiAvailable: Boolean = true, statements: StatementsData? = null, turnover: Long? = null, collateral: Long? = null,
    ) = AssessmentInput(
        product.code, rub(amount), term, rub(revenue), profit?.let(::rub), rub(payments), collateral?.let(::rub), kind,
        EntityStatus.ACTIVE, age, section, clean(), statements, bki, bkiAvailable,
        turnover?.let { TurnoverData("inn", true, 12, rub(it), rub(it)) }, documentsProvided = false,
    )

    private fun decide(i: AssessmentInput, p: Product) =
        CreditPolicy.decide(i, p, Scorecard.score(i, LoanMath.annuityPayment(i.amount, p.baseRate, i.termMonths)))

    @Test
    fun `стоп-факторы сохраняют порядок и имеют приоритет над недоступным БКИ и документами`() {
        val i = input(express, 5_000_000, 24, 14_000_000, 1_200_000, 38_000,
            bki = bki(38_000, overdue = 1000, worst = 97), bkiAvailable = false)
            .copy(companyStatus = EntityStatus.TERMINATED)
        val result = CreditPolicy.decide(i, express, grade(Grade.E))
        assertThat(result.outcome).isEqualTo(Outcome.REJECTED)
        assertThat(result.reasons.map { it.code }).containsExactly("COMPANY_NOT_ACTIVE", "CURRENT_OVERDUE", "OVERDUE_90", "LOW_SCORE")
        assertThat(result.offer).isNull()
        assertThat(result.infoRequest).isNull()
        assertThat(result.recommendation).isNull()
        assertThat(result.metrics).doesNotContainKeys("requestedPayment", "debtLoad")
    }

    @Test
    fun `недоступный БКИ останавливает рассмотрение до запроса документов и расчёта предложения`() {
        val i = input(express, 5_000_000, 24, 14_000_000, 1_200_000, 0, bkiAvailable = false)
        val result = CreditPolicy.decide(i, express.copy(autoDecisionLimit = rub(1_000_000)), grade(Grade.D))
        assertThat(result.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(result.reasons.map { it.code }).containsExactly("SOURCE_UNAVAILABLE")
        assertThat(result.infoRequest).isNull()
        assertThat(result.recommendation).isNull()
        assertThat(result.metrics).doesNotContainKeys("requestedPayment", "debtLoad")
    }

    @Test
    fun `документы запрашиваются до оснований для ручного рассмотрения`() {
        val i = input(express, 5_000_000, 24, 14_000_000, 1_200_000, 0)
            .copy(taxpayer = clean().copy(massAddress = true))
        val product = express.copy(autoDecisionLimit = rub(1_000_000))
        val result = CreditPolicy.decide(i, product, grade(Grade.D))
        assertThat(result.outcome).isEqualTo(Outcome.INFO_REQUESTED)
        assertThat(result.reasons.map { it.code }).containsExactly("DOCUMENTS_REQUIRED")
        assertThat(result.infoRequest!!.requiredDocuments).containsExactlyElementsOf(product.requiredDocuments)
        assertThat(result.recommendation).isNull()
        assertThat(result.metrics).doesNotContainKeys("requestedPayment", "debtLoad")
    }

    @Test
    fun `основания ручного рассмотрения сохраняют порядок и рекомендацию рассчитанного решения`() {
        val i = input(express, 1_500_000, 24, 9_600_000, 1_450_000, 38_000).copy(
            documentsProvided = true, documentInnMismatch = true,
            taxpayer = clean().copy(massAddress = true, massHead = true, unreliableInfo = true),
        )
        val result = CreditPolicy.decide(i, express.copy(autoDecisionLimit = rub(1_000_000)), grade(Grade.D))
        assertThat(result.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(result.recommendation).isEqualTo(Outcome.APPROVED)
        assertThat(result.offer!!.amount).isEqualByComparingTo(i.amount)
        assertThat(result.reasons.map { it.code }).containsExactly("ABOVE_AUTO_LIMIT", "GRADE_D", "FNS_FLAGS",
            "REVENUE_NOT_CONFIRMED", "DOCUMENT_INN_MISMATCH", "AFFORDABLE")
    }

    private fun grade(grade: Grade) = ScoreResult("test", grade.minScore, grade, emptyList(), BigDecimal.ZERO)

    @Test
    fun `кофейня — небольшая сумма, клиент банка, чистая история — одобрение`() {
        val i = input(express, 1_500_000, 24, 9_600_000, 1_450_000, 38_000, kind = EntityKind.IP, age = 41, section = 'I', turnover = 820_000)
        val d = decide(i, express)
        assertThat(d.outcome).isEqualTo(Outcome.APPROVED)
        assertThat(d.offer!!.amount).isEqualByComparingTo("1500000")
        assertThat(d.metrics["grade"]).isEqualTo("A")
    }

    @Test
    fun `металлообработка — сумма выше авто-лимита — ручное рассмотрение с рекомендацией одобрить`() {
        val i = input(investment, 20_000_000, 60, 86_400_000, 7_400_000, 405_000, statements = statements(86_400_000, 7_400_000),
            turnover = 7_200_000, collateral = 22_000_000)
        val d = decide(i, investment)
        assertThat(d.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(d.recommendation).isEqualTo(Outcome.APPROVED)
        assertThat(d.reasons.map { it.code }).contains("ABOVE_AUTO_LIMIT")
    }

    @Test
    fun `перевозки — высокая нагрузка — контрпредложение с меньшей суммой`() {
        val i = input(workingCapital, 12_000_000, 24, 31_000_000, 1_900_000, 350_000, section = 'H',
            bki = bki(350_000, worst = 12, inquiries = 2), statements = statements(31_000_000, 1_900_000), turnover = 2_400_000)
        val d = decide(i, workingCapital)
        assertThat(d.outcome).isEqualTo(Outcome.COUNTER_OFFER)
        assertThat(d.offer!!.amount).isLessThan(BigDecimal(12_000_000)).isGreaterThanOrEqualTo(BigDecimal(1_000_000))
        // Платёж по контрпредложению укладывается в 25% выручки вместе с текущими платежами
        val load = (d.offer!!.monthlyPayment + BigDecimal(350_000)).toDouble() / (31_000_000 / 12.0)
        assertThat(load).isLessThanOrEqualTo(0.25)
    }

    @Test
    fun `ИП без подтверждения выручки — запрос документов`() {
        val i = input(express, 5_000_000, 24, 14_000_000, 1_200_000, 0, kind = EntityKind.IP, age = 13, section = 'G', bki = bki(0))
        val d = decide(i, express)
        assertThat(d.outcome).isEqualTo(Outcome.INFO_REQUESTED)
        assertThat(d.infoRequest!!.requiredDocuments).isNotEmpty()
        // Ответ без документов: подтвердить выручку нечем — решает специалист
        val textOnly = decide(i.copy(documentsProvided = true), express)
        assertThat(textOnly.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(textOnly.reasons.map { it.code }).contains("REVENUE_NOT_CONFIRMED")
        // Декларация по УСН подтвердила выручку — решение по существу
        val source = "декларация по УСН за 2025 г., стр. 113"
        val withDeclaration = decide(i.copy(documentsProvided = true,
            documentRevenue = DocumentRevenue(UUID.randomUUID(), rub(14_000_000), rub(14_000_000), 2025, null, source)), express)
        assertThat(withDeclaration.outcome).isIn(Outcome.APPROVED, Outcome.COUNTER_OFFER)
        assertThat(withDeclaration.metrics["verifiedRevenueSource"]).isEqualTo(source)
    }

    @Test
    fun `молодой ИП — доход за неполный год в годовом выражении, нагрузка с запасом до порога`() {
        // «Лён»: зарегистрирован 15.09.2025, доход за 2025 год 4 200 000 ₽ за 108 дней → 14 194 444 ₽ в год
        val annual = DocumentRevenue(UUID.randomUUID(), rub(14_194_444), rub(4_200_000), 2025, 108,
            "декларация по УСН за 2025 г., стр. 113 (в годовом выражении)")
        val i = input(express, 5_000_000, 24, 14_000_000, 1_200_000, 0, kind = EntityKind.IP, age = 13, section = 'G', bki = bki(0))
            .copy(documentsProvided = true, documentRevenue = annual)
        val d = decide(i, express)
        assertThat(d.outcome).isEqualTo(Outcome.APPROVED)
        assertThat(d.metrics["debtLoad"] as BigDecimal).isLessThan(BigDecimal("0.24"))
        assertThat(d.reasons.map { it.code }).doesNotContain("REVENUE_DISCREPANCY", "REVENUE_NOT_CONFIRMED")
    }

    @Test
    fun `документ на чужой ИНН — ручное рассмотрение`() {
        val i = input(express, 1_500_000, 24, 9_600_000, 1_450_000, 38_000, kind = EntityKind.IP, age = 41, section = 'I', turnover = 820_000)
            .copy(documentInnMismatch = true)
        val d = decide(i, express)
        assertThat(d.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(d.recommendation).isEqualTo(Outcome.APPROVED)
        assertThat(d.reasons.map { it.code }).contains("DOCUMENT_INN_MISMATCH")
    }

    @Test
    fun `строительство — текущая просрочка и 90+ — отказ со стоп-факторами`() {
        val i = input(workingCapital, 8_000_000, 24, 58_000_000, 600_000, 720_000, section = 'F',
            bki = bki(720_000, overdue = 1_150_000, worst = 97, inquiries = 5), statements = statements(58_000_000, 600_000))
        val d = decide(i, workingCapital)
        assertThat(d.outcome).isEqualTo(Outcome.REJECTED)
        assertThat(d.reasons.map { it.code }).contains("CURRENT_OVERDUE", "OVERDUE_90")
        assertThat(d.reasons.all { it.clientText.isNotBlank() }).isTrue()
    }

    @Test
    fun `БКИ не ответило — ручное рассмотрение`() {
        val i = input(express, 3_000_000, 24, 42_000_000, 6_800_000, 0, section = 'J', bki = null, bkiAvailable = false,
            statements = statements(42_000_000, 6_800_000))
        assertThat(decide(i, express).outcome).isEqualTo(Outcome.MANUAL_REVIEW)
    }

    @Test
    fun `одна оценка риска — разные ставки на разных продуктах`() {
        val i = input(workingCapital, 5_000_000, 24, 60_000_000, 6_000_000, 0, statements = statements(60_000_000, 6_000_000))
        val score = Scorecard.score(i, BigDecimal(250_000))
        val wc = CreditPolicy.decide(i, workingCapital, score)
        val ex = CreditPolicy.decide(i.copy(productCode = "EXPRESS"), express, score)
        assertThat(wc.offer!!.rate).isNotEqualByComparingTo(ex.offer!!.rate)
        assertThat(Grade.of(score.score)).isEqualTo(score.grade)
    }

    @Test
    fun `каждый фактор скоринга объяснён`() {
        val i = input(express, 1_500_000, 24, 9_600_000, 1_450_000, 38_000, turnover = 820_000)
        val result = Scorecard.score(i, BigDecimal(78_000))
        assertThat(result.factors).isNotEmpty()
        assertThat(result.factors).allSatisfy { assertThat(it.explanation).isNotBlank() }
        assertThat(result.score).isEqualTo(600 + result.factors.sumOf { it.points })
    }
}
