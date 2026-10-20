package ru.smartcredit.mocks.sources

import com.fasterxml.jackson.annotation.JsonProperty
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.mocks.common.FaultMode
import ru.smartcredit.mocks.common.MockError
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import ru.smartcredit.mocks.common.SourceBadRequestException
import ru.smartcredit.mocks.registry.CompanyProfile
import ru.smartcredit.mocks.registry.CompanyRegistry
import ru.smartcredit.mocks.registry.SourceBehavior
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

// ---------------------------------------------------------------- «Прозрачный бизнес» (ФНС)

/** Открытые сведения о налогоплательщике (п. 1.1 ст. 102 НК РФ) и категория МСП (ст. 4 209-ФЗ). */
data class TaxpayerResponse(
    val inn: String,
    val year: Int,
    val averageHeadcount: Int,
    val taxRegimes: List<String>,
    /** Доходы и расходы по бухгалтерской отчётности — публикуются только для организаций. */
    val income: BigDecimal?,
    val expenses: BigDecimal?,
    val taxesPaid: BigDecimal,
    val arrears: BigDecimal,
    val taxOffencesCount: Int,
    val massAddress: Boolean,
    val massHead: Boolean,
    val unreliableInfo: Boolean,
    val smbCategory: String?,
)

// ---------------------------------------------------------------- ГИР БО

/** Бухгалтерская отчётность: показатели по кодам строк форм 0710001/0710002 (ФСБУ 4/2023). */
data class StatementsResponse(
    val inn: String,
    val year: Int,
    val okudBalance: String = "0710001",
    val okudFinancialResults: String = "0710002",
    val balance: Map<String, BigDecimal>,
    val financialResults: Map<String, BigDecimal>,
)

// ---------------------------------------------------------------- БКИ

data class BkiRequest(val inn: String, val consentDate: LocalDate?, val purpose: String? = null)

data class BkiObligation(
    val type: String,
    val creditor: String,
    val amount: BigDecimal,
    val currency: String = "RUB",
    val openedAt: LocalDate,
    val termMonths: Int,
    val outstanding: BigDecimal,
    val monthlyPayment: BigDecimal,
    val currentOverdue: BigDecimal,
    /** Платёжная дисциплина за 24 месяца: худшая просрочка в днях (0 — без просрочек). */
    val worstOverdueDays24m: Int,
    val status: String,
)

data class BkiSummary(
    val activeObligations: Int,
    val totalOutstanding: BigDecimal,
    val monthlyPayments: BigDecimal,
    val currentOverdue: BigDecimal,
    val worstOverdueDays24m: Int,
)

/** Кредитный отчёт по составу кредитной истории (218-ФЗ, ст. 4): основная и информационная части. */
data class BkiReport(
    val reportId: String,
    val generatedAt: LocalDate,
    val subjectInn: String,
    val subjectName: String,
    val obligations: List<BkiObligation>,
    val summary: BkiSummary,
    val inquiries30d: Int,
    val inquiries180d: Int,
    val rejections180d: Int,
)

// ---------------------------------------------------------------- АБС

data class TurnoverResponse(
    val inn: String,
    @get:JsonProperty("isClient")
    val isClient: Boolean,
    val months: Int,
    val averageMonthlyCredit: BigDecimal?,
    val averageMonthlyDebit: BigDecimal?,
)

@RestController
@Tag(name = "sources", description = "ФНС «Прозрачный бизнес», ГИР БО, БКИ, АБС")
class SourcesController(private val registry: CompanyRegistry, private val simulation: Simulation) {

    private fun profile(inn: String): CompanyProfile =
        registry.find(inn) ?: throw SourceBadRequestException("INVALID_INN", "ИНН $inn не прошёл проверку контрольных чисел")

    @GetMapping("/pb/v1/taxpayer")
    @Operation(summary = "«Прозрачный бизнес»: открытые сведения о налогоплательщике за прошлый год")
    fun taxpayer(@RequestParam inn: String): TaxpayerResponse {
        val p = profile(inn)
        simulation.before(Source.PB, inn)
        val t = p.taxpayer
        return TaxpayerResponse(
            inn = inn, year = 2025, averageHeadcount = t.employees, taxRegimes = listOf(t.taxRegime),
            income = t.incomeLastYear.takeIf { p.extract.kind == EntityKind.UL },
            expenses = t.expensesLastYear.takeIf { p.extract.kind == EntityKind.UL },
            taxesPaid = t.taxesPaidLastYear,
            arrears = t.arrears, taxOffencesCount = t.penalties, massAddress = t.massAddress, massHead = t.massHead,
            unreliableInfo = t.unreliableInfo, smbCategory = smbCategory(t.employees, t.incomeLastYear),
        )
    }

    @GetMapping("/girbo/v1/statements")
    @Operation(summary = "ГИР БО: бухгалтерская отчётность за прошлый год (у ИП отчётности нет — 404)")
    fun statements(@RequestParam inn: String): ResponseEntity<Any> {
        val p = profile(inn)
        simulation.before(Source.GIRBO, inn)
        val f = p.financials
        if (p.extract.kind == EntityKind.IP || f == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(MockError("NOT_FOUND", "В ГИР БО нет отчётности: индивидуальные предприниматели её не сдают"))
        }
        return ResponseEntity.ok(
            StatementsResponse(
                inn = inn, year = f.year,
                balance = mapOf("1300" to f.equity, "1410" to f.longTermBorrowings, "1510" to f.shortTermBorrowings,
                    "1520" to f.payables, "1600" to f.totalAssets),
                financialResults = mapOf("2110" to f.revenue, "2120" to f.costOfSales,
                    "2200" to f.revenue - f.costOfSales, "2330" to f.interestPayable, "2400" to f.netProfit),
            ),
        )
    }

    @PostMapping("/bki/v1/reports")
    @Operation(summary = "БКИ: кредитный отчёт. Без даты согласия субъекта запрос не принимается (218-ФЗ)")
    fun bki(@RequestBody request: BkiRequest): BkiReport {
        val p = profile(request.inn)
        if (request.consentDate == null) throw SourceBadRequestException("CONSENT_REQUIRED", "Нет согласия субъекта на получение кредитного отчёта")
        val forced = when (p.bkiBehavior) {
            SourceBehavior.TIMEOUT -> FaultMode.TIMEOUT
            SourceBehavior.ERROR -> FaultMode.ERROR
            SourceBehavior.NORMAL -> FaultMode.NONE
        }
        simulation.before(Source.BKI, request.inn, forced)
        val h = p.creditHistory
        val obligations = h.obligations.map {
            BkiObligation(it.kind, it.creditor, it.amount, "RUB", it.openedAt, it.termMonths, it.outstanding,
                it.monthlyPayment, it.currentOverdue, it.worstOverdueDays, if (it.closed) "CLOSED" else "ACTIVE")
        }
        val active = obligations.filter { it.status == "ACTIVE" }
        return BkiReport(
            reportId = UUID.nameUUIDFromBytes((request.inn + LocalDate.now()).toByteArray()).toString(),
            generatedAt = LocalDate.now(),
            subjectInn = request.inn,
            subjectName = p.extract.shortName ?: p.extract.fullName,
            obligations = obligations,
            summary = BkiSummary(
                activeObligations = active.size,
                totalOutstanding = active.sumOf { it.outstanding },
                monthlyPayments = active.sumOf { it.monthlyPayment },
                currentOverdue = active.sumOf { it.currentOverdue },
                worstOverdueDays24m = obligations.maxOfOrNull { it.worstOverdueDays24m } ?: 0,
            ),
            inquiries30d = h.inquiries30d,
            inquiries180d = h.inquiries180d,
            rejections180d = h.rejections180d,
        )
    }

    @GetMapping("/abs/v1/clients/{inn}/turnover")
    @Operation(summary = "АБС банка: средние обороты по расчётному счёту за 12 месяцев (внутренний источник)")
    fun turnover(@PathVariable inn: String): TurnoverResponse {
        val p = profile(inn)
        simulation.before(Source.ABS, inn)
        val credit = p.monthlyTurnover
        return TurnoverResponse(inn, credit != null, if (credit != null) 12 else 0, credit,
            credit?.multiply(BigDecimal("0.93"))?.setScale(0, java.math.RoundingMode.HALF_UP))
    }

    /** Категория субъекта МСП по ст. 4 209-ФЗ и ПП РФ № 265 (численность и доход). */
    private fun smbCategory(employees: Int, income: BigDecimal): String? = when {
        employees <= 15 && income <= BigDecimal(120_000_000) -> "MICRO"
        employees <= 100 && income <= BigDecimal(800_000_000) -> "SMALL"
        employees <= 250 && income <= BigDecimal(2_000_000_000) -> "MEDIUM"
        else -> null
    }
}
