package ru.smartcredit.api.document.usecase

import ru.smartcredit.api.document.StoredDocument

import ru.smartcredit.api.document.*
internal object UploadedDocumentEvent {
    fun payload(stored: StoredDocument): Map<String, Any?> = mapOf(
                "documentId" to stored.id, "fileName" to stored.fileName, "kind" to stored.kind?.name, "kindTitle" to stored.kind?.title,
                "year" to stored.docYear, "status" to stored.status.name,)
}
