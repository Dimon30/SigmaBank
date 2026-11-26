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

object ReportScan {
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

}
