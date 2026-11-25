package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ClientStages
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.Transitions
import org.springframework.stereotype.Service
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.document.DocumentQueryService
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.product.PurposeView
import ru.smartcredit.api.product.ScheduleRow
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/** Представления заявки для клиента; может вызываться внутри транзакции команды. */
@Service
class ApplicationQueryService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val products: ProductRepository,
    private val productService: ProductService,
    private val json: Jsonb,
    private val assessments: AssessmentRepository,
    private val contracts: ContractRepository,
    private val documents: DocumentQueryService,
    private val access: ApplicationAccess,
) {
    fun list(user: CurrentUser): List<ApplicationSummary> {
        val productNames = products.findActive().associate { it.id to it.name }
        return applications.listByCompany(user.requireCompany()).map {
            ApplicationSummary(it.id, it.number, it.status, it.status.title, ClientStages.of(it.status),
                it.productId?.let(productNames::get), it.amount, it.termMonths, it.createdAt, it.updatedAt)
        }
    }

    fun view(user: CurrentUser, id: UUID): ApplicationView {
        val app = load(user, id)
        val product = app.productId?.let(products::findById)
        return ApplicationView(
            id = app.id,
            number = app.number,
            status = app.status,
            statusTitle = app.status.title,
            stage = ClientStages.of(app.status),
            progress = ClientStages.progress(app.status, app.submittedAt != null),
            product = product?.let { ProductBrief(it.code, it.name, it.baseRate, it.repayment) },
            amount = app.amount,
            termMonths = app.termMonths,
            purpose = app.purpose?.let { PurposeView(it, it.title, it.hint) },
            purposeDescription = app.purposeDescription,
            form = json.tree(app.form),
            bkiConsent = app.bkiConsentAt != null,
            requiredDocuments = if (product != null && app.amount != null) product.documentsNeeded(app.amount) else emptyList(),
            estimate = estimate(product, app),
            canEdit = app.status == ApplicationStatus.DRAFT,
            canCancel = Transitions.allowed(app.status, ApplicationStatus.CANCELLED, ActorType.CLIENT),
            version = app.version,
            createdAt = app.createdAt,
            updatedAt = app.updatedAt,
            submittedAt = app.submittedAt,
            decision = decisionView(app),
            offer = offerView(app, product),
            infoRequest = assessments.latestInfoRequest(app.id)?.takeIf { app.status == ApplicationStatus.INFO_REQUESTED || it.state == "ANSWERED" }?.let {
                InfoRequestView(it.id, it.question, json.readList(it.requiredDocuments, String::class.java), it.state, it.answer,
                    it.requestedBy == "EMPLOYEE", it.createdAt)
            },
            contract = contracts.findByApplication(app.id)?.let {
                ContractView(it.number, it.signedAt, it.signatureId, "Простая электронная подпись (63-ФЗ, ст. 9)", it.documentHash,
                    it.disbursedAt, it.loanAccount, it.settlementAccount, json.readList(it.schedule, ScheduleRow::class.java))
            },
            documents = documents.views(app, user),
            timeline = events.listByApplication(app.id).mapNotNull(ClientTimeline::clientTimelineItem),
        )
    }

    private val decisionVisible = setOf(
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.REJECTED, ApplicationStatus.OFFER_ACCEPTED,
        ApplicationStatus.SIGNED, ApplicationStatus.ISSUED, ApplicationStatus.DECLINED,
    )

    private fun decisionView(app: Application): DecisionView? {
        if (app.status !in decisionVisible) return null
        val d = assessments.latestDecision(app.id) ?: return null
        val reasons = json.readList(d.reasons, Reason::class.java).map { it.clientText }.distinct()
        return DecisionView(d.outcome, d.clientMessage, reasons, d.createdAt)
    }

    private fun offerView(app: Application, requested: Product?): OfferView? {
        val o = assessments.latestOffer(app.id)?.takeIf { it.state != "WITHDRAWN" } ?: return null
        val product = products.findById(o.productId) ?: return null
        val total = o.monthlyPayment.multiply(BigDecimal(o.termMonths)).setScale(0, RoundingMode.HALF_UP)
        val changes = buildList {
            if (app.amount != null && o.amount.compareTo(app.amount) != 0) add("Сумма: ${rub(o.amount)} вместо ${rub(app.amount)}")
            if (app.termMonths != null && o.termMonths != app.termMonths) add("Срок: ${o.termMonths} мес. вместо ${app.termMonths}")
            if (requested != null && product.id != requested.id) add("Продукт: ${product.name} вместо ${requested.name}")
            if (requested != null && o.rate.compareTo(requested.baseRate) != 0) {
                add("Ставка ${o.rate.stripTrailingZeros().toPlainString()}% (базовая — ${requested.baseRate.stripTrailingZeros().toPlainString()}%)")
            }
        }
        return OfferView(o.id, product.code, product.name, o.amount, o.termMonths, o.rate,
            o.monthlyPayment.setScale(0, RoundingMode.HALF_UP), total, total.subtract(o.amount), o.state, o.expiresAt, changes)
    }

    private fun estimate(product: Product?, app: Application): Estimate? {
        if (product == null || app.amount == null || app.termMonths == null) return null
        if (app.amount <= BigDecimal.ZERO || app.termMonths <= 0) return null
        val calc = productService.calculate(product, app.amount, app.termMonths)
        return Estimate(product.baseRate, calc.monthlyPayment.setScale(0, RoundingMode.HALF_UP),
            calc.overpayment.setScale(0, RoundingMode.HALF_UP), "Предварительный расчёт по базовой ставке")
    }

    private fun load(user: CurrentUser, id: UUID): Application = access.load(user, id)

    private fun rub(value: BigDecimal) = MoneyFormat.rub(value)
}
