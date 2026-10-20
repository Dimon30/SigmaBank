package ru.smartcredit.fns.reports

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.random.Random

/**
 * Документы клиента в PDF: упрощённая одностраничная подача официальных форм — те же коды строк,
 * единицы измерения и реквизиты, без штрихкодов и служебных полей. Значения — одной колонкой
 * (текущий период), чтобы распознанный текст разбирался однозначно.
 * Шрифт DejaVu Sans (лицензия Bitstream Vera, см. fns/fonts/DejaVu-LICENSE.txt) встраивается в документ.
 */
object ReportPdf {
    private const val LEFT = 50f
    private const val RIGHT = 545f

    fun incomeStatement(form: IncomeStatementForm, director: String, signedAt: String): ByteArray = render { c ->
        var y = 790f
        c.textRight(RIGHT, y, "Форма по ОКУД 0710002", 9f)
        y -= 34
        c.centered(y, "Отчет о финансовых результатах", 15f, bold = true)
        y -= 20
        c.centered(y, "за ${form.year} г.", 12f)
        y -= 34
        c.text(LEFT, y, "Организация: ${form.organization}", 10f)
        y -= 16
        c.text(LEFT, y, "ИНН ${form.inn}" + (form.kpp?.let { "    КПП $it" } ?: ""), 10f)
        y -= 16
        form.okved?.let {
            c.text(LEFT, y, "Вид экономической деятельности (ОКВЭД 2): $it", 10f)
            y -= 16
        }
        c.text(LEFT, y, "Единица измерения: ${form.unit.title} (ОКЕИ ${form.unit.okei})", 10f)
        y -= 30

        val codeX = 380f
        c.line(LEFT, y + 14, RIGHT, y + 14)
        c.text(LEFT, y, "Наименование показателя", 10f, bold = true)
        c.text(codeX, y, "Код", 10f, bold = true)
        c.textRight(RIGHT, y, "За ${form.year} г.", 10f, bold = true)
        c.line(LEFT, y - 8, RIGHT, y - 8)
        y -= 26
        for ((code, title) in IncomeStatementLines.TITLES) {
            val value = form.lines[code] ?: continue
            c.text(LEFT, y, title, 10f)
            c.text(codeX, y, code, 10f)
            c.textRight(RIGHT, y, money(value), 10f)
            c.line(LEFT, y - 8, RIGHT, y - 8)
            y -= 24
        }
        y -= 40
        c.text(LEFT, y, "Руководитель  ______________  $director", 10f)
        y -= 22
        c.text(LEFT, y, signedAt, 10f)
    }

    fun usnDeclaration(form: UsnDeclarationForm, signer: String, signedAt: String): ByteArray = render { c ->
        var y = 790f
        c.text(LEFT, y, "ИНН ${form.inn}", 11f, bold = true)
        c.textRight(RIGHT, y, "Стр. 001", 9f)
        y -= 18
        c.text(LEFT, y, "Форма по КНД 1152017", 9f)
        y -= 28
        c.centered(y, "Налоговая декларация по налогу, уплачиваемому", 13f, bold = true)
        y -= 17
        c.centered(y, "в связи с применением упрощенной системы налогообложения", 13f, bold = true)
        y -= 30
        c.text(LEFT, y, "Номер корректировки 0    Налоговый период (код) 34    Отчетный год ${form.year}", 10f)
        y -= 18
        c.text(LEFT, y, "Налогоплательщик: ${form.taxpayer}", 10f)
        y -= 18
        c.text(LEFT, y, "Объект налогообложения: 1 – доходы", 10f)
        y -= 34

        c.text(LEFT, y, "Раздел 2.1.1. Расчет налога, уплачиваемого в связи с применением упрощенной", 10f, bold = true)
        y -= 14
        c.text(LEFT, y, "системы налогообложения (объект налогообложения - доходы)", 10f, bold = true)
        y -= 24
        val codeX = 380f
        c.line(LEFT, y + 14, RIGHT, y + 14)
        c.text(LEFT, y, "Показатели", 10f, bold = true)
        c.text(codeX, y, "Код строки", 10f, bold = true)
        c.textRight(RIGHT, y, "Значение (в рублях)", 10f, bold = true)
        c.line(LEFT, y - 8, RIGHT, y - 8)
        y -= 26

        fun group(title: String) {
            c.text(LEFT, y, title, 10f, bold = true)
            y -= 20
        }
        fun row(title: String, code: String, value: String) {
            c.text(LEFT + 12, y, title, 10f)
            c.text(codeX, y, code, 10f)
            c.textRight(RIGHT, y, value, 10f)
            y -= 20
        }
        group("Сумма полученных доходов нарастающим итогом:")
        UsnLines.INCOME.forEachIndexed { i, code -> row(UsnLines.PERIODS[i], code, money(form.incomeCumulative[i])) }
        y -= 6
        group("Налоговая ставка (%):")
        val rate = String.format(Locale.US, "%.1f", form.ratePercent)
        UsnLines.RATE.forEachIndexed { i, code -> row(UsnLines.PERIODS[i], code, rate) }
        y -= 6
        group("Сумма исчисленного налога (авансового платежа по налогу):")
        UsnLines.TAX.forEachIndexed { i, code ->
            val tax = form.ratePercent.multiply(java.math.BigDecimal(form.incomeCumulative[i])).movePointLeft(2).toLong()
            row(UsnLines.PERIODS[i], code, money(tax))
        }
        y -= 34
        c.text(LEFT, y, "Достоверность и полноту сведений подтверждаю:  $signer", 10f)
        y -= 20
        c.text(LEFT, y, "Дата $signedAt", 10f)
    }

    /**
     * «Скан» первой страницы: PNG в оттенках серого с лёгким шумом бумаги — так распознавание
     * проходит через OCR, как у документа, сфотографированного или отсканированного клиентом.
     */
    fun scan(pdf: ByteArray, dpi: Float = 200f): ByteArray = Loader.loadPDF(pdf).use { doc ->
        val image = PDFRenderer(doc).renderImageWithDPI(0, dpi, ImageType.GRAY)
        val noisy = BufferedImage(image.width, image.height, BufferedImage.TYPE_BYTE_GRAY)
        val raster = image.raster
        val out = noisy.raster
        val rnd = Random(1152017)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                var v = raster.getSample(x, y, 0)
                // Бумага чуть серее белого, редкие крапинки
                if (v > 235) v = 235 - rnd.nextInt(6)
                if (rnd.nextInt(2_000) == 0) v = 140 + rnd.nextInt(60)
                out.setSample(x, y, 0, v)
            }
        }
        ByteArrayOutputStream().also { ImageIO.write(noisy, "png", it) }.toByteArray()
    }

    /** Сумма с разрядами; отрицательная — в скобках, как принято в отчётности. */
    fun money(value: Long): String {
        val grouped = String.format(Locale.US, "%,d", kotlin.math.abs(value)).replace(',', ' ')
        return if (value < 0) "($grouped)" else grouped
    }

    private fun render(draw: (Canvas) -> Unit): ByteArray = PDDocument().use { doc ->
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        val regular = font(doc, "DejaVuSans.ttf")
        val bold = font(doc, "DejaVuSans-Bold.ttf")
        PDPageContentStream(doc, page).use { stream -> draw(Canvas(stream, regular, bold)) }
        ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
    }

    private fun font(doc: PDDocument, name: String): PDFont =
        ReportPdf::class.java.getResourceAsStream("/fns/fonts/$name")!!.use { PDType0Font.load(doc, it) }

    private class Canvas(private val s: PDPageContentStream, private val regular: PDFont, private val bold: PDFont) {
        fun text(x: Float, y: Float, text: String, size: Float, bold: Boolean = false) {
            s.beginText()
            s.setFont(if (bold) this.bold else regular, size)
            s.newLineAtOffset(x, y)
            s.showText(text)
            s.endText()
        }

        fun textRight(right: Float, y: Float, text: String, size: Float, bold: Boolean = false) =
            text(right - width(text, size, bold), y, text, size, bold)

        fun centered(y: Float, text: String, size: Float, bold: Boolean = false) =
            text((LEFT + RIGHT - width(text, size, bold)) / 2, y, text, size, bold)

        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            s.setLineWidth(0.6f)
            s.moveTo(x1, y1)
            s.lineTo(x2, y2)
            s.stroke()
        }

        private fun width(text: String, size: Float, bold: Boolean) =
            (if (bold) this.bold else regular).getStringWidth(text) / 1000f * size
    }
}
