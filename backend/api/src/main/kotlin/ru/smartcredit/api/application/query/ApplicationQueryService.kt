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
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.document.DocumentQueryService
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.product.PurposeView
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
    private val assessment: ApplicationAssessmentQuery,
    private val contract: ApplicationContractQuery,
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
            decision = assessment.decision(app),
            offer = assessment.offer(app, product),
            infoRequest = assessment.infoRequest(app),
            contract = contract.view(app.id),
            documents = documents.views(app, user),
            timeline = events.listByApplication(app.id).mapNotNull(ClientTimeline::clientTimelineItem),
        )
    }

    private fun estimate(product: Product?, app: Application): Estimate? {
        if (product == null || app.amount == null || app.termMonths == null) return null
        if (app.amount <= BigDecimal.ZERO || app.termMonths <= 0) return null
        val calc = productService.calculate(product, app.amount, app.termMonths)
        return Estimate(product.baseRate, calc.monthlyPayment.setScale(0, RoundingMode.HALF_UP),
            calc.overpayment.setScale(0, RoundingMode.HALF_UP), "Предварительный расчёт по базовой ставке")
    }

    private fun load(user: CurrentUser, id: UUID): Application = access.load(user, id)

}
