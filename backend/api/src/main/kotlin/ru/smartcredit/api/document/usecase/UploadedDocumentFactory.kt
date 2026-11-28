package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import ru.smartcredit.api.document.FileType
import ru.smartcredit.api.document.ReportRecognitionService
import ru.smartcredit.api.document.StoredDocument
import java.time.OffsetDateTime
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
internal class UploadedDocumentFactory(private val recognition: ReportRecognitionService, private val runtime: ru.smartcredit.api.runtime.RuntimeRole) {
    fun create(u: DocumentUpload): StoredDocument {
        val type = u.type
        val bytes = u.bytes
        val id = UUID.randomUUID()
        val fileName = safeName(u.name, type)
        val outcome = if (runtime.asynchronous) ru.smartcredit.api.document.RecognitionOutcome(DocumentStatus.UPLOADED, null, null, 0, null)
            else recognition.recognize(bytes, type)
        return outcome.let { r ->
            StoredDocument(
                id = id, applicationId = u.applicationId, companyId = u.companyId, uploadedBy = u.userId, fileName = fileName,
                contentType = type.contentType, sizeBytes = bytes.size.toLong(), sha256 = u.sha,
                storageKey = "${u.applicationId}/$id.${type.extension}", status = r.status, method = r.method, kind = r.parsed?.kind,
                docInn = r.parsed?.inn, docYear = r.parsed?.year, unit = r.parsed?.unit, lines = r.parsed?.lines.orEmpty(),
                recognitionMs = r.millis, error = r.error, createdAt = OffsetDateTime.now(),
            )
        }
    }
    private fun safeName(original: String?, type: FileType): String {
        val base = original?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filter { it >= ' ' && it !in "<>:\"|?*" }?.trim()?.take(120)
        return if (base.isNullOrBlank()) "document.${type.extension}" else base
    }
}
