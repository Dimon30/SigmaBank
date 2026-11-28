package ru.smartcredit.api.application.query

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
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
    val presentation: OfferPresentation = OfferPresentation(false, false, false, false),
)

data class OfferPresentation(@get:JsonProperty("isCounterOffer") val isCounterOffer: Boolean, val canAccept: Boolean, val canDecline: Boolean, val canSign: Boolean, val expired: Boolean = false)

data class InformationResponseState(val open: Boolean, val attachedDocumentCount: Int,
    val minAnswerLength: Int = ru.smartcredit.api.application.InformationReplyRules.MIN_LENGTH,
    val maxAnswerLength: Int = ru.smartcredit.api.application.InformationReplyRules.MAX_LENGTH)

data class InfoRequestView(
    val id: Long,
    val question: String,
    val requiredDocuments: List<String>,
    val state: String,
    val answer: String?,
    val fromSpecialist: Boolean,
    val createdAt: OffsetDateTime,
    val response: InformationResponseState = InformationResponseState(false, 0),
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

data class ApplicationIdentity(val id: UUID, val number: String, val status: ApplicationStatus, val statusTitle: String)
data class ApplicationFormView(val amount: BigDecimal?, val termMonths: Int?, val purposeDescription: String?, val form: JsonNode, val bkiConsent: Boolean)
data class ApplicationLifecycle(val stage: ClientStage, val progress: List<ProgressStep>, val canEdit: Boolean, val canCancel: Boolean,
    val version: Long, val createdAt: OffsetDateTime, val updatedAt: OffsetDateTime, val submittedAt: OffsetDateTime?,
    val canUseAssistant: Boolean)
data class ApplicationDetails(val identity: ApplicationIdentity, val form: ApplicationFormView, val lifecycle: ApplicationLifecycle)
data class ApplicationReview(val decision: DecisionView?, val infoRequest: InfoRequestView?)
data class ApplicationCredit(val review: ApplicationReview, val offer: OfferView?, val contract: ContractView?)

/** Контракт кабинета: реквизиты, условия, кредитные сведения, документы и история. */
data class ApplicationView(
    val details: ApplicationDetails,
    val terms: ApplicationTermsView,
    val credit: ApplicationCredit,
    val documents: List<DocumentView>,
    val timeline: List<TimelineItem>,
) {
    @get:JsonIgnore val id: UUID get() = details.identity.id
    @get:JsonIgnore val number: String get() = details.identity.number
    @get:JsonIgnore val status: ApplicationStatus get() = details.identity.status
    @get:JsonIgnore val statusTitle: String get() = details.identity.statusTitle
    @get:JsonIgnore val stage: ClientStage get() = details.lifecycle.stage
    @get:JsonIgnore val progress: List<ProgressStep> get() = details.lifecycle.progress
    @get:JsonIgnore val product: ProductBrief? get() = terms.product
    @get:JsonIgnore val amount: BigDecimal? get() = details.form.amount
    @get:JsonIgnore val termMonths: Int? get() = details.form.termMonths
    @get:JsonIgnore val purpose: PurposeView? get() = terms.purpose
    @get:JsonIgnore val purposeDescription: String? get() = details.form.purposeDescription
    @get:JsonIgnore val form: JsonNode get() = details.form.form
    @get:JsonIgnore val bkiConsent: Boolean get() = details.form.bkiConsent
    @get:JsonIgnore val requiredDocuments: List<String> get() = terms.requiredDocuments
    @get:JsonIgnore val estimate: Estimate? get() = terms.estimate
    @get:JsonIgnore val canEdit: Boolean get() = details.lifecycle.canEdit
    @get:JsonIgnore val canCancel: Boolean get() = details.lifecycle.canCancel
    @get:JsonIgnore val version: Long get() = details.lifecycle.version
    @get:JsonIgnore val createdAt: OffsetDateTime get() = details.lifecycle.createdAt
    @get:JsonIgnore val updatedAt: OffsetDateTime get() = details.lifecycle.updatedAt
    @get:JsonIgnore val submittedAt: OffsetDateTime? get() = details.lifecycle.submittedAt
    @get:JsonIgnore val decision: DecisionView? get() = credit.review.decision
    @get:JsonIgnore val offer: OfferView? get() = credit.offer
    @get:JsonIgnore val infoRequest: InfoRequestView? get() = credit.review.infoRequest
    @get:JsonIgnore val contract: ContractView? get() = credit.contract

    constructor(
        id: UUID,
        number: String,
        status: ApplicationStatus,
        statusTitle: String,
        stage: ClientStage,
        progress: List<ProgressStep>,
        product: ProductBrief?,
        amount: BigDecimal?,
        termMonths: Int?,
        purpose: PurposeView?,
        purposeDescription: String?,
        form: JsonNode,
        bkiConsent: Boolean,
        requiredDocuments: List<String>,
        estimate: Estimate?,
        canEdit: Boolean,
        canCancel: Boolean,
        version: Long,
        createdAt: OffsetDateTime,
        updatedAt: OffsetDateTime,
        submittedAt: OffsetDateTime?,
        decision: DecisionView?,
        offer: OfferView?,
        infoRequest: InfoRequestView?,
        contract: ContractView?,
        documents: List<DocumentView>,
        timeline: List<TimelineItem>,
    ) : this(
        ApplicationDetails(ApplicationIdentity(id, number, status, statusTitle),
            ApplicationFormView(amount, termMonths, purposeDescription, form, bkiConsent),
            ApplicationLifecycle(stage, progress, canEdit, canCancel, version, createdAt, updatedAt, submittedAt, canUseAssistant = false)),
        ApplicationTermsView(null, product, purpose, requiredDocuments, estimate),
        ApplicationCredit(ApplicationReview(decision, infoRequest), offer, contract), documents, timeline,
    )
}
