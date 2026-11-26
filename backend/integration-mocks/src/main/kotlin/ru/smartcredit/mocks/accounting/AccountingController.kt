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
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.mocks.registry.CompanyRegistry
import java.time.LocalDate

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
        val kind = AccountingDocumentKind.of(profile) ?: return emptyList()
        return listOf(AccountingDocument(kind.name, "${kind.title} за $YEAR год", YEAR, listOf("pdf", "png")))
    }

    @GetMapping("/accounting/v1/documents/{form}")
    @Operation(summary = "Документ: format=pdf — файл из учётной программы, format=png — скан первой страницы")
    fun document(@PathVariable form: String, @RequestParam inn: String, @RequestParam(defaultValue = "pdf") format: String): ResponseEntity<ByteArray> {
        val profile = registry.find(inn)?.takeIf { it.demo } ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).build()
        val kind = AccountingDocumentKind.of(profile)?.takeIf { it.name == form } ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).build()
        val pdf = when (kind) {
            ReportKind.INCOME_STATEMENT -> AccountingIncomeStatement.render(profile)
            ReportKind.USN_DECLARATION -> AccountingUsnDeclaration.render(profile)
        }
        return when (format) {
            "png" -> ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(ReportScan.scan(pdf))
            else -> ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(pdf)
        }
    }

    private val YEAR = LocalDate.now().year - 1
}
