package ru.smartcredit.api.auth

import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.crypto.EnvelopeEncryption
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.RegistryExtract
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

data class RegistrationSubmitted(val id: UUID, val accessToken: String, val status: RegistrationApplicationStatus, val submittedAt: OffsetDateTime)
data class RegistrationStatusRequest(val accessToken: String)
data class RegistrationStatusView(
    val status: RegistrationApplicationStatus,
    val statusTitle: String,
    val submittedAt: OffsetDateTime,
    val reviewedAt: OffsetDateTime?,
    val message: String?,
)
data class RegistrationDecisionRequest(val approved: Boolean, val rejectionMessage: String? = null)
data class RegistrationReviewItem(
    val id: UUID,
    val inn: String,
    val companyName: String,
    val companyKind: String,
    val ogrn: String,
    val applicantName: String,
    val position: String,
    val phone: String,
    val email: String,
    val submittedAt: OffsetDateTime,
)

private data class StoredRegistrationApplicant(
    val request: RegistrationRequest,
    val passwordHash: String,
    val extract: RegistryExtract,
)

@Service
class RegistrationApplicationService internal constructor(
    private val preparation: RegistrationPreparation,
    private val repository: RegistrationApplicationRepository,
    private val imageProcessor: PassportImageProcessor,
    private val vault: EnvelopeEncryption,
    private val json: Jsonb,
    private val passwords: PasswordEncoder,
    private val credentials: RegistrationCredentials,
    private val eligibility: RegistrationEligibility,
    private val writer: RegistrationWriter,
) {
    fun submit(request: RegistrationRequest, passportPage2: MultipartFile, passportPage3: MultipartFile): RegistrationSubmitted {
        val prepared = preparation.prepare(request)
        val page2 = imageProcessor.process(passportPage2.bytes, 2)
        val page3 = imageProcessor.process(passportPage3.bytes, 3)
        val normalized = request.copy(
            inn = prepared.extract.inn,
            login = prepared.login,
            email = prepared.email,
            phone = RegistrationValidation.phone(request.phone)!!,
            password = "",
        )
        val applicant = StoredRegistrationApplicant(
            request = normalized,
            passwordHash = passwords.encode(request.password)!!,
            extract = prepared.extract,
        )
        val sealedApplicant = vault.seal(json.write(applicant).encodeToByteArray(), ByteArray(0))
        val sealedPage2 = vault.seal(page2, "passport-page-2".encodeToByteArray())
        val sealedPage3 = vault.seal(page3, "passport-page-3".encodeToByteArray())
        val id = UUID.randomUUID()
        val token = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val accessToken = Base64.getUrlEncoder().withoutPadding().encodeToString(token)
        val now = OffsetDateTime.now()
        repository.insert(
            RegistrationApplicationRow(
                id = id,
                status = RegistrationApplicationStatus.PENDING,
                statusTokenHash = sha256(accessToken.encodeToByteArray()),
                applicantCiphertext = sealedApplicant.file,
                applicantWrappedKey = sealedApplicant.wrappedKey,
                passportPage2 = sealedPage2.file,
                passportPage2WrappedKey = sealedPage2.wrappedKey,
                passportPage3 = sealedPage3.file,
                passportPage3WrappedKey = sealedPage3.wrappedKey,
                submittedAt = now,
                reviewedAt = null,
                reviewedBy = null,
                rejectionMessage = null,
            ),
        )
        return RegistrationSubmitted(id, accessToken, RegistrationApplicationStatus.PENDING, now)
    }

    fun status(id: UUID, accessToken: String): RegistrationStatusView {
        if (accessToken.length !in 32..64) throw NotFoundException("Заявка не найдена")
        val request = repository.status(id, sha256(accessToken.encodeToByteArray())) ?: throw NotFoundException("Заявка не найдена")
        return RegistrationStatusView(
            status = request.status,
            statusTitle = when (request.status) {
                RegistrationApplicationStatus.PENDING -> "Данные проверяются сотрудниками банка"
                RegistrationApplicationStatus.APPROVED -> "Заявка одобрена"
                RegistrationApplicationStatus.REJECTED -> "Заявка отклонена"
            },
            submittedAt = request.submittedAt,
            reviewedAt = request.reviewedAt,
            message = request.rejectionMessage,
        )
    }

    fun pendingForBank(): List<RegistrationReviewItem> = repository.findPending().map { row ->
        val applicant = openApplicant(row)
        val extract = applicant.extract
        RegistrationReviewItem(
            id = row.id,
            inn = extract.inn,
            companyName = extract.shortName ?: extract.fullName,
            companyKind = if (extract.kind == EntityKind.UL) "Юридическое лицо" else "Индивидуальный предприниматель",
            ogrn = extract.ogrn,
            applicantName = listOfNotNull(applicant.request.lastName, applicant.request.firstName, applicant.request.middleName?.takeIf(String::isNotBlank)).joinToString(" "),
            position = applicant.request.position,
            phone = applicant.request.phone,
            email = applicant.request.email,
            submittedAt = row.submittedAt,
        )
    }

    fun passportPage(id: UUID, page: Int): ByteArray {
        if (page != 2 && page != 3) throw NotFoundException("Страница не найдена")
        val row = repository.findForReview(id) ?: throw NotFoundException("Заявка не найдена")
        val ciphertext = (if (page == 2) row.passportPage2 else row.passportPage3)
            ?: throw NotFoundException("Фото паспорта удалено")
        val wrappedKey = (if (page == 2) row.passportPage2WrappedKey else row.passportPage3WrappedKey)
            ?: throw NotFoundException("Фото паспорта удалено")
        return vault.openFile(ciphertext, wrappedKey)
    }

    @Transactional
    fun decide(id: UUID, reviewer: CurrentUser, decision: RegistrationDecisionRequest) {
        if (!reviewer.isEmployee) throw ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Решение доступно только сотрудникам банка")
        val row = repository.lockPending(id) ?: throw NotFoundException("Заявка не найдена или уже рассмотрена")
        val status: RegistrationApplicationStatus
        val message: String?
        if (decision.approved) {
            val applicant = openApplicant(row)
            credentials.check(applicant.request.login, applicant.request.email)
            eligibility.check(applicant.extract.inn, applicant.extract)
            writer.createApproved(applicant.request, applicant.passwordHash, applicant.extract, row.submittedAt)
            status = RegistrationApplicationStatus.APPROVED
            message = null
        } else {
            val rejection = decision.rejectionMessage?.trim().orEmpty()
            if (rejection.length < 5 || rejection.length > MAX_REJECTION_LENGTH) {
                throw BadRequestException("REJECTION_MESSAGE_REQUIRED", "Укажите причину отказа (от 5 до 500 символов)")
            }
            status = RegistrationApplicationStatus.REJECTED
            message = rejection
        }
        if (repository.markDecided(id, status, reviewer.id, OffsetDateTime.now(), message) != 1) {
            throw NotFoundException("Заявка уже рассмотрена")
        }
    }

    private fun openApplicant(row: RegistrationApplicationRow): StoredRegistrationApplicant {
        val ciphertext = row.applicantCiphertext ?: throw NotFoundException("Данные заявки удалены")
        val wrappedKey = row.applicantWrappedKey ?: throw NotFoundException("Данные заявки удалены")
        return json.read(vault.openFile(ciphertext, wrappedKey).decodeToString(), StoredRegistrationApplicant::class.java)
    }

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    companion object {
        private const val TOKEN_BYTES = 32
        private const val MAX_REJECTION_LENGTH = 500
        private val random = SecureRandom()
    }
}
