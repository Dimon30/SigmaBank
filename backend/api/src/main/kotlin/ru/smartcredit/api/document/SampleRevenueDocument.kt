package ru.smartcredit.api.document

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.springframework.stereotype.Service
import ru.smartcredit.api.company.Company
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.reports.IncomeStatementForm
import ru.smartcredit.fns.reports.ReportPdf
import ru.smartcredit.fns.reports.ReportUnit
import ru.smartcredit.fns.reports.UsnDeclarationForm
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

/** A visibly labelled sample for the current company, available only through demo-mode endpoints. */
@Service
class SampleRevenueDocument(private val accounting: AccountingClient) {
    fun generate(company: Company): ByteArray {
        val source = accounting.list(company.inn).firstOrNull()
        val bytes = if (source != null) accounting.download(company.inn, source.form, "pdf") else template(company)
        return Loader.loadPDF(bytes).use { document ->
            val font = ReportPdf::class.java.getResourceAsStream("/fns/fonts/DejaVuSans.ttf")!!.use { PDType0Font.load(document, it) }
            document.pages.forEach { page ->
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.beginText()
                    stream.setFont(font, 10f)
                    stream.newLineAtOffset(50f, 28f)
                    stream.showText("ТЕСТОВЫЙ ДОКУМЕНТ — ВЫМЫШЛЕННЫЕ ДАННЫЕ")
                    stream.endText()
                }
            }
            document.documentInformation.title = "Тестовый файл с выручкой — ${company.inn}"
            ByteArrayOutputStream().use { output -> document.save(output); output.toByteArray() }
        }
    }

    private fun template(company: Company): ByteArray {
        val year = DocumentEvidencePolicy.latestYear()
        val name = (company.shortName ?: company.fullName ?: company.displayName).replace(Regex("\\s+"), " ").take(70)
        return if (company.kind == EntityKind.IP) {
            ReportPdf.usnDeclaration(UsnDeclarationForm(company.inn, name, year,
                listOf(3_000_000, 6_000_000, 9_000_000, 12_000_000), BigDecimal("6.0")), "Учебный образец", "Не для подачи в ФНС")
        } else {
            ReportPdf.incomeStatement(IncomeStatementForm(company.inn, company.kpp, name, company.okvedMain,
                year, ReportUnit.RUB, mapOf("2110" to 12_000_000, "2400" to 1_200_000)), "Учебный образец", "Не для подачи в ФНС")
        }
    }
}
