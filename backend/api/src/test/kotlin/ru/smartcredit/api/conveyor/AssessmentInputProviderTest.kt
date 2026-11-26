package ru.smartcredit.api.conveyor

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.Company
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.DocumentEvidence
import ru.smartcredit.api.assessment.model.DocumentRevenue
import ru.smartcredit.api.document.query.DocumentEvidenceQuery
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.BkiSummaryData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

class AssessmentInputProviderTest {
    private val companies = mockk<CompanyRepository>()
    private val products = mockk<ProductRepository>()
    private val assessments = mockk<CreditDecisionRepository>()
    private val sourceResults = mockk<SourceResultRepository>()
    private val documents = mockk<DocumentEvidenceQuery>()
    private val json = Jsonb(JsonMapper.builder().addModule(KotlinModule.Builder().build()).build())
    private val provider = AssessmentInputProvider(AssessmentRequestQuery(products, json), AssessmentBusinessQuery(companies),
        AssessmentExternalQuery(AssessmentSourceQueryService(sourceResults, json)), AssessmentDocumentQuery(assessments, documents))
    private val now = OffsetDateTime.parse("2026-11-25T10:00:00Z")
    private val today = now.toLocalDate()
    private val company = Company(
        id = UUID.randomUUID(), inn = "0199100220", kind = EntityKind.UL, brand = null, ogrn = null, kpp = null,
        fullName = "Тестовая компания", shortName = null, registeredAt = LocalDate.of(2023, 5, 10),
        status = EntityStatus.ACTIVE, statusText = null, regionCode = null, regionName = null, locality = null,
        headName = null, headTitle = null, founders = emptyList(), authorizedCapital = null,
        okvedMain = "25.62", okvedMainName = null, okvedExtra = emptyList(), taxAuthority = null, registrySyncedAt = null,
    )
    private val productId = UUID.randomUUID()
    private val app = Application(
        id = UUID.randomUUID(), number = "TEST-1", companyId = company.id, applicantId = UUID.randomUUID(),
        productId = productId, status = ApplicationStatus.SCORING, amount = BigDecimal("20000000"), termMonths = 60,
        purpose = Purpose.EQUIPMENT, purposeDescription = null, form = "{}", bkiConsentAt = now,
        submittedAt = now, decidedAt = null, assigneeId = null, version = 0, createdAt = now, updatedAt = now,
    )

    @BeforeEach
    fun defaults() {
        every { companies.findById(company.id) } returns company
        val product = mockk<Product>()
        every { product.code } returns "INVESTMENT"
        every { products.findById(productId) } returns product
        every { sourceResults.sources(app.id) } returns emptyList()
        every { assessments.documentsProvided(app.id) } returns false
        every { documents.evidence(any()) } returns DocumentEvidence(null, false)
    }

    @Test
    fun `снимок объединяет числовую форму компанию ответы источников и подтверждение документами`() {
        val taxpayer = TaxpayerData(company.inn, 2025, 10, listOf("УСН"), null, null, BigDecimal("100000"),
            BigDecimal.ZERO, 0, false, false, false, "MICRO")
        val statements = StatementsData(company.inn, 2025, mapOf("1600" to BigDecimal("40000000")),
            mapOf("2110" to BigDecimal("86400000"), "2400" to BigDecimal("7400000")))
        val bki = BkiReportData("BKI-1", today, company.inn, company.fullName!!, emptyList(),
            BkiSummaryData(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0), 0, 1, 0)
        val turnover = TurnoverData(company.inn, true, 12, BigDecimal("7200000"), null)
        val documentRevenue = DocumentRevenue(UUID.randomUUID(), BigDecimal("86400000"), BigDecimal("86400000"),
            2025, null, "отчёт о финансовых результатах за 2025 г., стр. 2110")
        val withForm = app.copy(form = """
            {"finance":{"annualRevenue":86400000,"netProfit":7400000,"monthlyLoanPayments":38000},
             "collateral":{"value":30000000}}
        """.trimIndent())
        every { sourceResults.sources(app.id) } returns listOf(
            source(SourceCode.PB, "OK", json.write(taxpayer)),
            source(SourceCode.GIRBO, "OK", json.write(statements)),
            source(SourceCode.BKI, "OK", json.write(bki)),
            source(SourceCode.ABS, "OK", json.write(turnover)),
        )
        every { assessments.documentsProvided(app.id) } returns true
        every { documents.evidence(withForm) } returns DocumentEvidence(documentRevenue, true)

        assertThat(provider.build(withForm, today)).isEqualTo(AssessmentInput(
            productCode = "INVESTMENT", amount = BigDecimal("20000000"), termMonths = 60,
            declaredRevenue = BigDecimal("86400000"), declaredProfit = BigDecimal("7400000"),
            declaredMonthlyPayments = BigDecimal("38000"), collateralValue = BigDecimal("30000000"),
            companyKind = EntityKind.UL, companyStatus = EntityStatus.ACTIVE, businessAgeMonths = 42, okvedSection = 'C',
            taxpayer = taxpayer, statements = statements, bki = bki, bkiAvailable = true, turnover = turnover,
            documentsProvided = true, documentRevenue = documentRevenue, documentInnMismatch = true,
        ))
    }

    @ParameterizedTest
    @CsvSource("OK,true", "NOT_FOUND,true", "UNAVAILABLE,false", "ERROR,false")
    fun `ответ БКИ без кредитной истории остаётся доступным источником`(status: String, available: Boolean) {
        every { sourceResults.sources(app.id) } returns listOf(source(SourceCode.BKI, status, null))

        val input = provider.build(app, today)

        assertThat(input.bkiAvailable).isEqualTo(available)
        assertThat(input.bki).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOT_FOUND", "UNAVAILABLE", "ERROR"])
    fun `payload неуспешного источника не разбирается даже когда содержит некорректный JSON`(status: String) {
        every { sourceResults.sources(app.id) } returns listOf(SourceCode.PB, SourceCode.GIRBO, SourceCode.BKI, SourceCode.ABS)
            .map { source(it, status, "not JSON") }

        val input = provider.build(app, today)

        assertThat(input.taxpayer).isNull()
        assertThat(input.statements).isNull()
        assertThat(input.bki).isNull()
        assertThat(input.turnover).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "{}",
        "{\"finance\":{\"annualRevenue\":null,\"netProfit\":null,\"monthlyLoanPayments\":null},\"collateral\":{\"value\":null}}",
        "{\"finance\":{\"annualRevenue\":\"100\",\"netProfit\":\"5\",\"monthlyLoanPayments\":\"8\"},\"collateral\":{\"value\":\"10\"}}",
    ])
    fun `отсутствующие null и строковые финансы не превращаются в числа`(form: String) {
        val input = provider.build(app.copy(form = form), today)

        assertThat(input.declaredRevenue).isEqualByComparingTo("0")
        assertThat(input.declaredMonthlyPayments).isEqualByComparingTo("0")
        assertThat(input.declaredProfit).isNull()
        assertThat(input.collateralValue).isNull()
        assertThat(input.bkiAvailable).isFalse()
        assertThat(input.documentsProvided).isFalse()
        assertThat(input.documentRevenue).isNull()
        assertThat(input.documentInnMismatch).isFalse()
    }

    @Test
    fun `сборщик сохраняет числовые значения а не подменяет отдельную валидацию заявки`() {
        val input = provider.build(app.copy(form = """
            {"finance":{"annualRevenue":0,"netProfit":-125.5,"monthlyLoanPayments":-1},"collateral":{"value":0.01}}
        """.trimIndent()), today)

        assertThat(input.declaredRevenue).isEqualByComparingTo("0")
        assertThat(input.declaredProfit).isEqualByComparingTo("-125.5")
        assertThat(input.declaredMonthlyPayments).isEqualByComparingTo("-1")
        assertThat(input.collateralValue).isEqualByComparingTo("0.01")
    }

    @ParameterizedTest
    @CsvSource("2023-05-10,2026-11-25,42", "2026-10-26,2026-11-25,0", "2026-10-25,2026-11-25,1",
        "2025-02-28,2026-02-27,11", "2026-12-25,2026-11-25,-1")
    fun `возраст бизнеса считается полными месяцами на дату оценки`(registered: String, date: String, months: Int) {
        every { companies.findById(company.id) } returns company.copy(registeredAt = LocalDate.parse(registered))

        assertThat(provider.build(app, LocalDate.parse(date)).businessAgeMonths).isEqualTo(months)
    }

    @Test
    fun `неполные сведения компании сохраняют отсутствие статуса и отрасли а неизвестный возраст равен нулю`() {
        every { companies.findById(company.id) } returns company.copy(
            kind = EntityKind.IP, registeredAt = null, okvedMain = null, status = null,
        )

        val input = provider.build(app, today)

        assertThat(input.companyKind).isEqualTo(EntityKind.IP)
        assertThat(input.companyStatus).isNull()
        assertThat(input.okvedSection).isNull()
        assertThat(input.businessAgeMonths).isZero()
    }

    private fun source(code: SourceCode, status: String, payload: String?): StoredSourceResult =
        StoredSourceResult(code, status, payload, 1, null, now)
}
