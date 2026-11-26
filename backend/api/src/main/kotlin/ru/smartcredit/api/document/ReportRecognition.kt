package ru.smartcredit.api.document

import org.springframework.stereotype.Service
import ru.smartcredit.fns.reports.ParsedReport
import ru.smartcredit.fns.reports.ReportText
import java.io.IOException

data class RecognitionOutcome(
    val status: DocumentStatus,
    val method: RecognitionMethod?,
    val parsed: ParsedReport?,
    val millis: Int?,
    val error: String?,
)

/** Разбор отчётности и результат распознавания; не зависит от заявки, хранилища и кредитных правил. */
@Service
class ReportRecognitionService(private val recognizer: DocumentRecognizer) {
    fun recognize(bytes: ByteArray, type: FileType): RecognitionOutcome = try {
        val r = recognizer.recognize(bytes, type)
        val parsed = ReportText.parse(r.text)
        // ИНН, период и пригодность для оценки проверяются отдельно от распознавания формы.
        val status = if (parsed.kind != null && parsed.revenue != null) DocumentStatus.RECOGNIZED else DocumentStatus.UNRECOGNIZED
        RecognitionOutcome(status, r.method, parsed, r.millis, null)
    } catch (e: RecognitionException) {
        RecognitionOutcome(DocumentStatus.FAILED, null, null, null, e.message)
    } catch (e: IOException) {
        RecognitionOutcome(DocumentStatus.FAILED, null, null, null, "файл повреждён или защищён паролем")
    }
}
