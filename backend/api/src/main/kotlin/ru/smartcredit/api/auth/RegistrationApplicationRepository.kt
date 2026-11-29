package ru.smartcredit.api.auth

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.OffsetDateTime
import java.util.UUID

enum class RegistrationApplicationStatus { PENDING, APPROVED, REJECTED }

data class RegistrationApplicationRow(
    val id: UUID,
    val status: RegistrationApplicationStatus,
    val statusTokenHash: ByteArray,
    val applicantCiphertext: ByteArray?,
    val applicantWrappedKey: ByteArray?,
    val passportPage2: ByteArray?,
    val passportPage2WrappedKey: ByteArray?,
    val passportPage3: ByteArray?,
    val passportPage3WrappedKey: ByteArray?,
    val submittedAt: OffsetDateTime,
    val reviewedAt: OffsetDateTime?,
    val reviewedBy: UUID?,
    val rejectionMessage: String?,
)

data class RegistrationApplicationStatusRow(
    val id: UUID,
    val status: RegistrationApplicationStatus,
    val submittedAt: OffsetDateTime,
    val reviewedAt: OffsetDateTime?,
    val rejectionMessage: String?,
)

@Repository
class RegistrationApplicationRepository(private val jdbc: JdbcClient) {
    private val mapper = RowMapper { rs, _ ->
        RegistrationApplicationRow(
            id = rs.getObject("id", UUID::class.java),
            status = RegistrationApplicationStatus.valueOf(rs.getString("status")),
            statusTokenHash = rs.getBytes("status_token_hash"),
            applicantCiphertext = rs.getBytes("applicant_ciphertext"),
            applicantWrappedKey = rs.getBytes("applicant_wrapped_key"),
            passportPage2 = rs.getBytes("passport_page_2"),
            passportPage2WrappedKey = rs.getBytes("passport_page_2_wrapped_key"),
            passportPage3 = rs.getBytes("passport_page_3"),
            passportPage3WrappedKey = rs.getBytes("passport_page_3_wrapped_key"),
            submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java),
            reviewedAt = rs.getObject("reviewed_at", OffsetDateTime::class.java),
            reviewedBy = rs.getObject("reviewed_by", UUID::class.java),
            rejectionMessage = rs.getString("rejection_message"),
        )
    }

    fun insert(row: RegistrationApplicationRow) {
        jdbc.sql(
            """insert into registration_requests (id, status, status_token_hash, applicant_ciphertext, applicant_wrapped_key,
                passport_page_2, passport_page_2_wrapped_key, passport_page_3, passport_page_3_wrapped_key, submitted_at)
                values (:id, 'PENDING', :tokenHash, :applicant, :applicantKey, :page2, :page2Key, :page3, :page3Key, :submittedAt)""",
        ).param("id", row.id).param("tokenHash", row.statusTokenHash)
            .param("applicant", row.applicantCiphertext).param("applicantKey", row.applicantWrappedKey)
            .param("page2", row.passportPage2).param("page2Key", row.passportPage2WrappedKey)
            .param("page3", row.passportPage3).param("page3Key", row.passportPage3WrappedKey)
            .param("submittedAt", row.submittedAt).update()
    }

    fun findPending(): List<RegistrationApplicationRow> =
        jdbc.sql("select * from registration_requests where status='PENDING' order by submitted_at, id")
            .query(mapper).list()

    fun findForReview(id: UUID): RegistrationApplicationRow? =
        jdbc.sql("select * from registration_requests where id=:id and status='PENDING'")
            .param("id", id).query(mapper).optional().orElse(null)

    fun lockPending(id: UUID): RegistrationApplicationRow? =
        jdbc.sql("select * from registration_requests where id=:id and status='PENDING' for update")
            .param("id", id).query(mapper).optional().orElse(null)

    fun status(id: UUID, tokenHash: ByteArray): RegistrationApplicationStatusRow? =
        jdbc.sql("select id, status, submitted_at, reviewed_at, rejection_message from registration_requests where id=:id and status_token_hash=:tokenHash")
            .param("id", id).param("tokenHash", tokenHash).query { rs, _ ->
                RegistrationApplicationStatusRow(
                    id = rs.getObject("id", UUID::class.java),
                    status = RegistrationApplicationStatus.valueOf(rs.getString("status")),
                    submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java),
                    reviewedAt = rs.getObject("reviewed_at", OffsetDateTime::class.java),
                    rejectionMessage = rs.getString("rejection_message"),
                )
            }.optional().orElse(null)

    fun markDecided(id: UUID, status: RegistrationApplicationStatus, reviewerId: UUID, at: OffsetDateTime, message: String?): Int =
        jdbc.sql(
            """update registration_requests set status=:status, reviewed_by=:reviewer, reviewed_at=:at,
                rejection_message=:message, applicant_ciphertext=null, applicant_wrapped_key=null,
                passport_page_2=null, passport_page_2_wrapped_key=null,
                passport_page_3=null, passport_page_3_wrapped_key=null
                where id=:id and status='PENDING'""",
        ).param("status", status.name).param("reviewer", reviewerId).param("at", at).param("message", message)
            .param("id", id).update()
}
