package ru.smartcredit.api.document

import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import ru.smartcredit.api.config.AppProperties
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** Поддерживаемые форматы — по сигнатуре файла, а не по расширению или заголовку клиента. */
enum class FileType(val contentType: String, val extension: String) {
    PDF("application/pdf", "pdf"),
    PNG("image/png", "png"),
    JPEG("image/jpeg", "jpg");

    companion object {
        fun detect(bytes: ByteArray): FileType? = when {
            bytes.startsWith("%PDF-".toByteArray()) -> PDF
            bytes.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) -> PNG
            bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) -> JPEG
            else -> null
        }

        private fun ByteArray.startsWith(prefix: ByteArray) = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
    }
}

class RecognitionException(message: String) : RuntimeException(message)

data class Recognition(val method: RecognitionMethod, val text: String, val millis: Int)

/**
 * Tesseract (Apache-2.0) через командную строку: изображение → текст.
 * Процесс ограничен таймаутом; stdout читается целиком, stderr отбрасывается.
 */
@Component
class Ocr(private val props: AppProperties) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Есть ли OCR в окружении — проверяется один раз. */
    val available: Boolean by lazy {
        runCatching {
            val p = ProcessBuilder(props.documents.ocrCommand, "--version")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false).also { if (!it) log.warn("OCR недоступен: команда {} не найдена", props.documents.ocrCommand) }
    }

    fun recognize(image: Path): String {
        if (!available) throw RecognitionException("Распознавание изображений недоступно на сервере")
        val process = ProcessBuilder(props.documents.ocrCommand, image.toString(), "stdout", "-l", props.documents.ocrLanguages, "--psm", "6")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        // stdout читаем в отдельном потоке: процесс не встанет на заполненном буфере, а таймаут сработает
        var output = ""
        val reader = Thread.ofVirtual().start { output = process.inputStream.readAllBytes().decodeToString() }
        if (!process.waitFor(props.documents.ocrTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            throw RecognitionException("Распознавание не уложилось в ${props.documents.ocrTimeout.toSeconds()} с")
        }
        reader.join(5_000)
        if (process.exitValue() != 0) throw RecognitionException("OCR завершился с ошибкой (код ${process.exitValue()})")
        return output
    }
}

/** Текст документа: из текстового слоя PDF, а если его нет (скан) — через OCR первых страниц. */
@Component
class DocumentRecognizer(private val ocr: Ocr, private val props: AppProperties) {

    fun recognize(bytes: ByteArray, type: FileType): Recognition {
        val started = System.nanoTime()
        fun done(method: RecognitionMethod, text: String) = Recognition(method, text, ((System.nanoTime() - started) / 1_000_000).toInt())
        return when (type) {
            FileType.PDF -> Loader.loadPDF(bytes).use { doc ->
                val pages = minOf(doc.numberOfPages, props.documents.maxPages)
                val text = PDFTextStripper().apply { sortByPosition = true; startPage = 1; endPage = pages }.getText(doc)
                if (text.count(Char::isLetterOrDigit) >= MIN_TEXT_LAYER) {
                    done(RecognitionMethod.PDF_TEXT, text)
                } else {
                    // Отсканированный PDF: текстового слоя нет — рендерим страницы и распознаём
                    val renderer = PDFRenderer(doc)
                    val ocrText = (0 until pages).joinToString("\n") { page ->
                        withTempFile("png") { file ->
                            ImageIO.write(renderer.renderImageWithDPI(page, 300f, ImageType.GRAY), "png", file.toFile())
                            ocr.recognize(file)
                        }
                    }
                    done(RecognitionMethod.OCR, ocrText)
                }
            }
            FileType.PNG, FileType.JPEG -> withTempFile(type.extension) { file ->
                Files.write(file, bytes)
                done(RecognitionMethod.OCR, ocr.recognize(file))
            }
        }
    }

    private fun <T> withTempFile(extension: String, block: (Path) -> T): T {
        val dir = Path.of(props.documents.tempDir).toAbsolutePath().normalize()
        Files.createDirectories(dir)
        runCatching { Files.setPosixFilePermissions(dir, setOf(
            java.nio.file.attribute.PosixFilePermission.OWNER_READ,
            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
            java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE,
        )) }
        val file = try {
            Files.createTempFile(dir, "document-", ".$extension", java.nio.file.attribute.PosixFilePermissions.asFileAttribute(setOf(
                java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
            )))
        } catch (_: UnsupportedOperationException) {
            Files.createTempFile(dir, "document-", ".$extension")
        }
        return try {
            block(file)
        } finally {
            Files.deleteIfExists(file)
        }
    }

    companion object {
        /** Меньше значимых символов — считаем, что текстового слоя нет. */
        private const val MIN_TEXT_LAYER = 40
    }
}
