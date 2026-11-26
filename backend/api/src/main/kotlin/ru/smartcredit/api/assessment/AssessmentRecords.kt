package ru.smartcredit.api.assessment

import ru.smartcredit.api.integration.SourceCode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class StoredSourceResult(
    val source: SourceCode,
    val status: String,
    val payload: String?,
    val latencyMs: Int?,
    val error: String?,
    val createdAt: OffsetDateTime,
)

data class StoredScoring(
    val id: Long,
    val modelVersion: String,
    val score: Int,
    val grade: String,
    val pd: BigDecimal,
    val factors: String,
    val inputs: String,
    val createdAt: OffsetDateTime,
)

data class StoredDecision(
    val id: Long,
    val outcome: Outcome,
    val decidedBy: String,
    val employeeId: UUID?,
    val policyVersion: String,
    val scoringId: Long?,
    val recommendation: Outcome?,
    val reasons: String,
    val clientMessage: String,
    val metrics: String,
    val comment: String?,
    val createdAt: OffsetDateTime,
)

data class StoredOffer(
    val id: Long,
    val decisionId: Long,
    val productId: UUID,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
    val state: String,
    val expiresAt: OffsetDateTime,
    val createdAt: OffsetDateTime,
)

data class StoredInfoRequest(
    val id: Long,
    val requestedBy: String,
    val employeeId: UUID?,
    val reasonCode: String,
    val question: String,
    val requiredDocuments: String,
    val answer: String?,
    val state: String,
    val createdAt: OffsetDateTime,
    val answeredAt: OffsetDateTime?,
)
