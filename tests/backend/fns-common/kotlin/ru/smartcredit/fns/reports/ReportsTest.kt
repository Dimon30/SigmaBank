package ru.smartcredit.fns.reports

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import javax.imageio.ImageIO

class ReportsTest {

    private fun textOf(pdf: ByteArray): String =
        Loader.loadPDF(pdf).use { PDFTextStripper().apply { sortByPosition = true }.getText(it) }

    private val metal = IncomeStatementForm(
        inn = "0199100220", kpp = "019901001", organization = "ООО «ПРОФИЛЬ-М»", okved = "25.62", year = 2025,
        unit = ReportUnit.THOUSAND,
        lines = mapOf("2110" to 86_400, "2120" to -70_300, "2200" to 9_800, "2330" to -1_900, "2300" to 9_250, "2400" to 7_400),
    )

    @Test
    fun `отчёт о финансовых результатах — PDF разбирается обратно, тысячи переводятся в рубли`() {
        val parsed = ReportText.parse(textOf(ReportPdf.incomeStatement(metal, "МЕТАЛЛОВ И. В.", "28 марта 2026 г.")))

        assertThat(parsed.kind).isEqualTo(ReportKind.INCOME_STATEMENT)
        assertThat(parsed.inn).isEqualTo("0199100220")
        assertThat(parsed.year).isEqualTo(2025)
        assertThat(parsed.unit).isEqualTo(ReportUnit.THOUSAND)
        assertThat(parsed.revenue).isEqualByComparingTo("86400000")
        assertThat(parsed.netProfit).isEqualByComparingTo("7400000")
        assertThat(parsed.lines["2120"]).isEqualByComparingTo("-70300000")
        assertThat(parsed.usable).isTrue()
    }

    @Test
    fun `разряды не путаются — значение с трёхзначной первой группой`() {
        val form = metal.copy(lines = mapOf("2110" to 386_400_150, "2400" to 105))
        val parsed = ReportText.parse(textOf(ReportPdf.incomeStatement(form, "МЕТАЛЛОВ И. В.", "28 марта 2026 г.")))
        assertThat(parsed.revenue).isEqualByComparingTo("386400150000")
        assertThat(parsed.netProfit).isEqualByComparingTo("105000")
    }

    @Test
    fun `декларация по УСН — доход за налоговый период из строки 113 раздела 2_1_1`() {
        val form = UsnDeclarationForm("019910040431", "Индивидуальный предприниматель ТОРГОВЦЕВ МАКСИМ ОЛЕГОВИЧ", 2025,
            listOf(0, 0, 620_000, 4_200_000), BigDecimal("6.0"))
        val parsed = ReportText.parse(textOf(ReportPdf.usnDeclaration(form, "ТОРГОВЦЕВ М. О.", "20.04.2026")))

        assertThat(parsed.kind).isEqualTo(ReportKind.USN_DECLARATION)
        assertThat(parsed.inn).isEqualTo("019910040431")
        assertThat(parsed.year).isEqualTo(2025)
        assertThat(parsed.revenue).isEqualByComparingTo("4200000")
        assertThat(parsed.lines["112"]).isEqualByComparingTo("620000")
        assertThat(parsed.lines["110"]).isEqualByComparingTo("0")
        assertThat(parsed.revenueLine).isEqualTo("113")
    }

    @Test
    fun `текст после OCR — пробелы внутри ИНН, буква О вместо нуля, рамки таблицы`() {
        val ocr = """
            Отчет о финансовых результатах
            за 2025 г.
            ИНН 0199 1002 20   КПП 019901001
            Единица измерения: в млн рублей (ОКЕИ 385)
            Выручка | 2110 | 1 2О4
            Чистая прибыль (убыток) | 2400 | (3)
        """.trimIndent()
        val parsed = ReportText.parse(ocr)
        assertThat(parsed.inn).isEqualTo("0199100220")
        assertThat(parsed.unit).isEqualTo(ReportUnit.MILLION)
        assertThat(parsed.revenue).isEqualByComparingTo("1204000000")
        assertThat(parsed.netProfit).isEqualByComparingTo("-3000000")
    }

    @Test
    fun `год декларации берётся после кода налогового периода при искажённой OCR подписи`() {
        val ocr = """
            @Mopma no KH, 1152017
            HanorosBbli nepvog (kog) 34 =OTYeTHbIN rog 2025
            3a HanoroBbin nepuog 113 9 600 000
            lata 20.04.2026
        """.trimIndent()
        assertThat(ReportText.parse(ocr).year).isEqualTo(2025)
    }

    @Test
    fun `чужой документ — вид не определён, сумм нет`() {
        val parsed = ReportText.parse("Счёт на оплату № 15 от 01.02.2026\nИтого: 120 000")
        assertThat(parsed.kind).isNull()
        assertThat(parsed.revenue).isNull()
        assertThat(parsed.usable).isFalse()
    }

    @Test
    fun `скан — PNG страницы в оттенках серого`() {
        val png = ReportScan.scan(ReportPdf.incomeStatement(metal, "МЕТАЛЛОВ И. В.", "28 марта 2026 г."), dpi = 100f)
        val image = ImageIO.read(png.inputStream())
        assertThat(image.width).isBetween(800, 840)
        assertThat(png.size).isLessThan(3_000_000)
    }
}
