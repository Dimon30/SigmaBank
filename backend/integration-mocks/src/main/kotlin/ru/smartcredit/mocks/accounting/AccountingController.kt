package ru.smartcredit.mocks.accounting

import ru.smartcredit.fns.reports.ReportScan
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.reports.IncomeStatementForm
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportPdf
import ru.smartcredit.fns.reports.ReportUnit
import ru.smartcredit.fns.reports.UsnDeclarationForm
import ru.smartcredit.mocks.registry.CompanyProfile
import ru.smartcredit.mocks.registry.CompanyRegistry
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AccountingDocument(val form: String, val title: String, val year: Int, val formats: List<String>)

/**
 * Бухгалтерия клиента (учётная программа): отдаёт документы, которые клиент приложит к заявке, —
 * отчёт о финансовых результатах (ОКУД 0710002) для организаций и декларацию по УСН (КНД 1152017)
 * для ИП. Цифры согласованы с остальными данными клиента в симуляторе. Документы есть только
 * у демо-клиентов: правдоподобный документ на произвольный ИНН симулятор не формирует.
 */
@RestController
@Tag(name = "accounting", description = "Бухгалтерия клиента: документы для подтверждения выручки")
class AccountingController(private val registry: CompanyRegistry) {

    @GetMapping("/accounting/v1/documents")
    @Operation(summary = "Какие документы есть в бухгалтерии клиента")
    fun list(@RequestParam inn: String): List<AccountingDocument> {
        val profile = registry.find(inn)?.takeIf { it.demo } ?: return emptyList()
        val kind = kindOf(profile) ?: return emptyList()
        return listOf(AccountingDocument(kind.name, "${kind.title} за $YEAR год", YEAR, listOf("pdf", "png")))
    }

    @GetMapping("/accounting/v1/documents/{form}")
    @Operation(summary = "Документ: format=pdf — файл из учётной программы, format=png — скан первой страницы")
    fun document(@PathVariable form: String, @RequestParam inn: String, @RequestParam(defaultValue = "pdf") format: String): ResponseEntity<ByteArray> {
        val profile = registry.find(inn)?.takeIf { it.demo } ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).build()
        val kind = kindOf(profile)?.takeIf { it.name == form } ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).build()
        val pdf = when (kind) {
            ReportKind.INCOME_STATEMENT -> incomeStatement(profile)
            ReportKind.USN_DECLARATION -> usnDeclaration(profile)
        }
        return when (format) {
            "png" -> ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(ReportScan.scan(pdf))
            else -> ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(pdf)
        }
    }

    private fun kindOf(p: CompanyProfile): ReportKind? = when {
        p.extract.kind == EntityKind.UL && p.financials != null -> ReportKind.INCOME_STATEMENT
        p.extract.kind == EntityKind.IP && p.taxpayer.taxRegime == "УСН" -> ReportKind.USN_DECLARATION
        else -> null
    }

    /** ОФР в тысячах рублей. Прибыль до налогообложения выводится из чистой прибыли (20% налога на прибыль на ОСНО). */
    private fun incomeStatement(p: CompanyProfile): ByteArray {
        val f = p.financials!!
        val beforeTax = if (p.taxpayer.taxRegime == "ОСНО") f.netProfit.divide(BigDecimal("0.8"), 0, RoundingMode.HALF_UP) else f.netProfit
        val salesProfit = beforeTax.add(f.interestPayable)
        val lines = mapOf(
            IncomeStatementLines.REVENUE to thousands(f.revenue),
            IncomeStatementLines.COST_OF_SALES to -thousands(f.costOfSales),
            IncomeStatementLines.SALES_PROFIT to thousands(salesProfit),
            IncomeStatementLines.INTEREST_PAYABLE to -thousands(f.interestPayable),
            IncomeStatementLines.PROFIT_BEFORE_TAX to thousands(beforeTax),
            IncomeStatementLines.NET_PROFIT to thousands(f.netProfit),
        )
        val e = p.extract
        val form = IncomeStatementForm(e.inn, e.kpp, e.shortName ?: e.fullName, e.mainActivity?.code, f.year, ReportUnit.THOUSAND, lines)
        return ReportPdf.incomeStatement(form, initials(e.head), "28 марта ${f.year + 1} г.")
    }

    /**
     * Декларация по УСН (объект «доходы», ставка 6%): доходы нарастающим итогом (строки 110–113)
     * распределяются по дням деятельности — если ИП зарегистрирован в отчётном году, до регистрации доходов нет.
     */
    private fun usnDeclaration(p: CompanyProfile): ByteArray {
        val e = p.extract
        val total = p.taxpayer.incomeLastYear
        val start = maxOf(LocalDate.of(YEAR, 1, 1), e.registeredAt ?: LocalDate.of(YEAR, 1, 1))
        val end = LocalDate.of(YEAR, 12, 31)
        val activeDays = ChronoUnit.DAYS.between(start, end) + 1
        val cumulative = listOf(3, 6, 9).map { month ->
            val periodEnd = LocalDate.of(YEAR, month, 1).withDayOfMonth(LocalDate.of(YEAR, month, 1).lengthOfMonth())
            val days = if (periodEnd.isBefore(start)) 0 else ChronoUnit.DAYS.between(start, periodEnd) + 1
            total.multiply(BigDecimal(days)).divide(BigDecimal(activeDays), -3, RoundingMode.HALF_UP).toLong()
        } + total.toLong()
        val form = UsnDeclarationForm(e.inn, e.fullName, YEAR, cumulative, BigDecimal("6.0"))
        return ReportPdf.usnDeclaration(form, initials(e.head), "20.04.${YEAR + 1}")
    }

    private fun thousands(rub: BigDecimal): Long = rub.divide(BigDecimal(1000), 0, RoundingMode.HALF_UP).toLong()

    private fun initials(head: PersonName?): String = head?.let {
        "${it.lastName} ${it.firstName.first()}." + (it.middleName?.let { m -> " ${m.first()}." } ?: "")
    } ?: ""

    companion object {
        /** Последний завершённый отчётный год. */
        private val YEAR = LocalDate.now().year - 1
    }
}
