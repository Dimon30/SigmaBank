package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentRepository
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
internal class UploadPreparationQuery(private val access: DocumentAccess, private val documents: DocumentRepository, private val limits: UploadDocumentLimits) {
    fun prepare(user: CurrentUser, applicationId: UUID, bytes: ByteArray): UploadPreparation {
        val app = access.loadForUpload(user, applicationId)
        val type = UploadFileValidation.detect(bytes)
        val existing = documents.listByApplication(app.id)
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        // Повторная загрузка того же файла не создаёт дубликат
        existing.firstOrNull { it.sha256 == sha }?.let { return UploadPreparation(app, type, sha, it.id) }
        limits.check(existing.size)

        return UploadPreparation(app, type, sha, null)
    }
}
