package ru.smartcredit.api.backoffice

import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.Factor
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.company.CompanyView
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.ScheduleRow
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

/** Группы очереди: что требует решения специалиста, что идёт по конвейеру, что ждёт клиента, что закрыто. */
enum class QueueGroup(val title: String, val statuses: Set<ApplicationStatus>) {
    REVIEW("Ждут решения специалиста", setOf(ApplicationStatus.MANUAL_REVIEW)),
    PIPELINE("Обрабатывает конвейер", setOf(ApplicationStatus.SUBMITTED, ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING)),
    CLIENT("Ждут клиента", setOf(ApplicationStatus.INFO_REQUESTED, ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.OFFER_ACCEPTED, ApplicationStatus.SIGNED)),
    CLOSED("Завершены", setOf(ApplicationStatus.ISSUED, ApplicationStatus.REJECTED, ApplicationStatus.DECLINED, ApplicationStatus.CANCELLED)),
}

data class QueueItem(
    val id: UUID,
    val number: String,
    val companyName: String,
    val inn: String,
    val productName: String?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val status: ApplicationStatus,
    val statusTitle: String,
    val group: QueueGroup,
    val score: Int?,
    val grade: String?,
    val recommendation: Outcome?,
    val flags: List<String>,
    val assignee: String?,
    val submittedAt: OffsetDateTime?,
    val updatedAt: OffsetDateTime,
    val slaDueAt: OffsetDateTime?,
    val slaOverdue: Boolean,
)

data class QueueResponse(val items: List<QueueItem>, val counts: Map<QueueGroup, Int>)

data class SourceView(
    val source: SourceCode,
    val title: String,
    val status: String,
    val statusTitle: String,
    val latencyMs: Int?,
    val error: String?,
    val receivedAt: OffsetDateTime,
)

data class ScoringView(
    val score: Int,
    val grade: String,
    val pd: BigDecimal,
    val qualityCategory: String,
    val modelVersion: String,
    val factors: List<Factor>,
    val createdAt: OffsetDateTime,
)

data class DecisionBankView(
    val id: Long,
    val outcome: Outcome,
    val decidedBy: String,
    val employeeName: String?,
    val policyVersion: String,
    val recommendation: Outcome?,
    val reasons: List<Reason>,
    val clientMessage: String,
    val metrics: JsonNode,
    val comment: String?,
    val createdAt: OffsetDateTime,
)

data class BankTimelineItem(val id: Long, val type: String, val title: String, val description: String?, val at: OffsetDateTime, val actor: String)

data class DossierApplication(
    val id: UUID,
    val number: String,
    val status: ApplicationStatus,
    val statusTitle: String,
    val productCode: String?,
    val productName: String?,
    val productBaseRate: BigDecimal?,
    val productMinAmount: BigDecimal?,
    val productMaxAmount: BigDecimal?,
    val productMinTerm: Int?,
    val productMaxTerm: Int?,
    val autoDecisionLimit: BigDecimal?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purposeTitle: String?,
    val purposeDescription: String?,
    val form: JsonNode,
    val bkiConsentAt: OffsetDateTime?,
    val submittedAt: OffsetDateTime?,
    val assignee: String?,
    val assigneeId: UUID?,
    val version: Long,
)

data class DossierOffer(
    val productName: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
    val state: String,
    val expiresAt: OffsetDateTime,
)

data class DossierContract(
    val number: String,
    val signedAt: OffsetDateTime?,
    val signatureId: String?,
    val documentHash: String,
    val disbursedAt: OffsetDateTime?,
    val loanAccount: String?,
    val schedule: List<ScheduleRow>,
)

data class DossierActions(
    val canAssign: Boolean,
    val canDecide: Boolean,
    val canRequestInfo: Boolean,
    /** Лимит решения сотрудника (руководитель — без лимита). */
    val decisionLimit: BigDecimal?,
)

data class Dossier(
    val application: DossierApplication,
    val company: CompanyView,
    val taxpayer: TaxpayerData?,
    val statements: StatementsData?,
    val creditReport: BkiReportData?,
    val turnover: TurnoverData?,
    val sources: List<SourceView>,
    val scoring: ScoringView?,
    val decisions: List<DecisionBankView>,
    val recommendedOffer: OfferTerms?,
    val offer: DossierOffer?,
    val infoRequest: InfoRequestBankView?,
    val contract: DossierContract?,
    val documents: List<DocumentView>,
    val timeline: List<BankTimelineItem>,
    val actions: DossierActions,
)

data class InfoRequestBankView(
    val question: String,
    val requiredDocuments: List<String>,
    val requestedBy: String,
    val state: String,
    val answer: String?,
    val createdAt: OffsetDateTime,
    val answeredAt: OffsetDateTime?,
)

data class EmployeeDecisionRequest(
    val outcome: Outcome,
    val amount: BigDecimal? = null,
    val termMonths: Int? = null,
    val rate: BigDecimal? = null,
    /** Объяснение для клиента — обязательно, клиент видит его в кабинете. */
    val clientMessage: String,
    /** Внутренний комментарий для аудита. */
    val comment: String? = null,
)

data class EmployeeInfoRequest(val question: String, val requiredDocuments: List<String> = emptyList())
