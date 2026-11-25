package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ClientStage
import ru.smartcredit.api.application.ProgressStep
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.product.PurposeView
import ru.smartcredit.api.product.Repayment
import ru.smartcredit.api.product.ScheduleRow
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class ProductBrief(val code: String, val name: String, val rateFrom: BigDecimal, val repayment: Repayment)

data class Estimate(val rate: BigDecimal, val monthlyPayment: BigDecimal, val overpayment: BigDecimal, val note: String)

/** Решение банка глазами клиента: итог и причины простыми словами. */
data class DecisionView(
    val outcome: Outcome,
    val message: String,
    val reasons: List<String>,
    val decidedAt: OffsetDateTime,
)

/** Предложение банка: условия и чем они отличаются от запроса. */
data class OfferView(
    val id: Long,
    val productCode: String,
    val productName: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
    val totalPayment: BigDecimal,
    val overpayment: BigDecimal,
    val state: String,
    val expiresAt: OffsetDateTime,
    val changes: List<String>,
)

data class InfoRequestView(
    val id: Long,
    val question: String,
    val requiredDocuments: List<String>,
    val state: String,
    val answer: String?,
    val fromSpecialist: Boolean,
    val createdAt: OffsetDateTime,
)

/** Договор: подпись и выдача. График платежей появляется после выдачи. */
data class ContractView(
    val number: String,
    val signedAt: OffsetDateTime?,
    val signatureId: String?,
    val signatureMethod: String,
    val documentHash: String,
    val disbursedAt: OffsetDateTime?,
    val loanAccount: String?,
    val settlementAccount: String?,
    val schedule: List<ScheduleRow>,
)

data class TimelineItem(
    val id: Long,
    val type: String,
    val title: String,
    val description: String?,
    val at: OffsetDateTime,
    val actor: String,
)

data class ApplicationSummary(
    val id: UUID,
    val number: String,
    val status: ApplicationStatus,
    val statusTitle: String,
    val stage: ClientStage,
    val productName: String?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
)

data class ApplicationView(
    val id: UUID,
    val number: String,
    val status: ApplicationStatus,
    val statusTitle: String,
    val stage: ClientStage,
    val progress: List<ProgressStep>,
    val product: ProductBrief?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purpose: PurposeView?,
    val purposeDescription: String?,
    val form: JsonNode,
    val bkiConsent: Boolean,
    val requiredDocuments: List<String>,
    val estimate: Estimate?,
    val canEdit: Boolean,
    val canCancel: Boolean,
    val version: Long,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
    val submittedAt: OffsetDateTime?,
    val decision: DecisionView?,
    val offer: OfferView?,
    val infoRequest: InfoRequestView?,
    val contract: ContractView?,
    val documents: List<DocumentView>,
    val timeline: List<TimelineItem>,
)

