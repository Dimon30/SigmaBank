package ru.smartcredit.api.document.usecase

import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.FileType
import java.util.UUID

import ru.smartcredit.api.document.*
internal data class UploadPreparation(val application: ru.smartcredit.api.application.Application, val type: FileType, val sha: String, val duplicateId: UUID?)
internal data class DocumentUpload(val prepared: UploadPreparation, val user: CurrentUser, val name: String?, val bytes: ByteArray) {
    val type get() = prepared.type
    val sha get() = prepared.sha
    val applicationId get() = prepared.application.id
    val companyId get() = prepared.application.companyId
    val userId get() = user.id
}
