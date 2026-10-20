package ru.smartcredit.api.application

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.PurposeView
import ru.smartcredit.api.product.Repayment
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.util.UUID

data class CreateDraftRequest(
    val productCode: String? = null,
    val amount: BigDecimal? = null,
    val termMonths: Int? = null,
    val purpose: Purpose? = null,
    val purposeDescription: String? = null,
)

/** Автосохранение: передаются только изменённые поля; form сливается с сохранённой. */
data class UpdateDraftRequest(
    val productCode: String? = null,
    val amount: BigDecimal? = null,
    val termMonths: Int? = null,
    val purpose: Purpose? = null,
    val purposeDescription: String? = null,
    val form: JsonNode? = null,
    val bkiConsent: Boolean? = null,
)

data class ProductBrief(val code: String, val name: String, val rateFrom: BigDecimal, val repayment: Repayment)

data class Estimate(val rate: BigDecimal, val monthlyPayment: BigDecimal, val overpayment: BigDecimal, val note: String)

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
    val timeline: List<TimelineItem>,
)

@Service
class ApplicationService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val products: ProductRepository,
    private val productService: ProductService,
    private val idempotency: Idempotency,
    private val json: Jsonb,
) {
    @Transactional
    fun createDraft(user: CurrentUser, request: CreateDraftRequest): ApplicationView {
        val product = request.productCode?.let { productService.find(it) }
        val app = Application(
            id = UUID.randomUUID(),
            number = applications.nextNumber(),
            companyId = user.requireCompany(),
            applicantId = user.id,
            productId = product?.id,
            status = ApplicationStatus.DRAFT,
            amount = request.amount?.also(::requirePositive),
            termMonths = request.termMonths?.also(::requirePositiveTerm),
            purpose = request.purpose,
            purposeDescription = request.purposeDescription?.take(MAX_TEXT),
            form = "{}",
            bkiConsentAt = null, submittedAt = null, decidedAt = null, assigneeId = null, version = 0,
            createdAt = OffsetDateTime.now(), updatedAt = OffsetDateTime.now(),
        )
        applications.insert(app)
        events.append(app, EventTypes.DRAFT_CREATED, ActorType.CLIENT, user.id, user.name, to = ApplicationStatus.DRAFT,
            payload = mapOf("product" to product?.code, "amount" to app.amount, "termMonths" to app.termMonths))
        return view(user, app.id)
    }

    @Transactional
    fun updateDraft(user: CurrentUser, id: UUID, expectedVersion: Long, r: UpdateDraftRequest): ApplicationView {
        val app = load(user, id)
        if (app.status != ApplicationStatus.DRAFT) {
            throw ConflictException("NOT_EDITABLE", "Заявка уже отправлена — изменить её нельзя")
        }
        val productId = r.productCode?.let { productService.find(it).id } ?: app.productId
        val form = (json.tree(app.form) as ObjectNode).let { current -> r.form?.let { json.merge(current, it) } ?: current }
        val changes = DraftChanges(
            productId = productId,
            amount = r.amount?.also(::requirePositive) ?: app.amount,
            termMonths = r.termMonths?.also(::requirePositiveTerm) ?: app.termMonths,
            purpose = r.purpose ?: app.purpose,
            purposeDescription = r.purposeDescription?.take(MAX_TEXT) ?: app.purposeDescription,
            form = json.write(form),
            bkiConsentAt = when (r.bkiConsent) {
                true -> app.bkiConsentAt ?: OffsetDateTime.now()
                false -> null
                null -> app.bkiConsentAt
            },
        )
        if (!applications.updateDraft(id, expectedVersion, changes)) {
            throw ConflictException("VERSION_CONFLICT", "Заявку изменили в другой вкладке — обновите страницу",
                mapOf("currentVersion" to applications.findById(id)?.version))
        }
        return view(user, id)
    }

    @Transactional
    fun submit(user: CurrentUser, id: UUID, idempotencyKey: String): ApplicationView {
        if (!idempotency.claim(user.id, idempotencyKey, "submit:$id")) return view(user, id)
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.SUBMITTED, ActorType.CLIENT)
        val problems = validateForSubmit(app)
        if (problems.isNotEmpty()) {
            throw UnprocessableException("INCOMPLETE_APPLICATION", "Заполните обязательные поля заявки", problems)
        }
        transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED)
        return view(user, id)
    }

    @Transactional
    fun cancel(user: CurrentUser, id: UUID): ApplicationView {
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.CANCELLED, ActorType.CLIENT)
        transition(app, ApplicationStatus.CANCELLED, ActorType.CLIENT, user, EventTypes.CANCELLED)
        return view(user, id)
    }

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
            timeline = events.listByApplication(app.id).mapNotNull(EventTypes::clientTimelineItem),
        )
    }

    /** Переход статуса и событие — в одной транзакции (вызывающий метод транзакционный). */
    fun transition(app: Application, to: ApplicationStatus, actor: ActorType, user: CurrentUser?, eventType: String,
                   payload: Map<String, Any?> = emptyMap()) {
        Transitions.check(app.status, to, actor)
        if (!applications.updateStatus(app.id, app.version, to)) {
            throw ConflictException("VERSION_CONFLICT", "Заявку уже изменили — обновите страницу")
        }
        events.append(app, eventType, actor, user?.id, user?.name, app.status, to, payload)
    }

    /** Проверка полноты перед отправкой: список полей с понятными сообщениями. */
    fun validateForSubmit(app: Application): List<FieldProblem> {
        val problems = mutableListOf<FieldProblem>()
        val product = app.productId?.let(products::findById)
        if (product == null) {
            problems += FieldProblem("productCode", "Выберите кредитный продукт")
        } else {
            checkTerms(product, app, problems)
        }
        val form = json.tree(app.form)
        val revenue = form.at("/finance/annualRevenue")
        if (!revenue.isNumber || revenue.decimalValue() <= BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.annualRevenue", "Укажите выручку за последний год")
        }
        val payments = form.at("/finance/monthlyLoanPayments")
        if (!payments.isNumber || payments.decimalValue() < BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.monthlyLoanPayments", "Укажите платежи по текущим кредитам (0, если их нет)")
        }
        if (product?.collateral == Collateral.REQUIRED) {
            if (form.at("/collateral/type").asString("").isBlank()) {
                problems += FieldProblem("form.collateral.type", "Выберите, что будет в залоге")
            }
            val value = form.at("/collateral/value")
            if (!value.isNumber || value.decimalValue() <= BigDecimal.ZERO) {
                problems += FieldProblem("form.collateral.value", "Укажите примерную стоимость залога")
            }
        }
        if (product?.guaranteeRequired == true && !form.at("/guarantee/ownerGuarantee").asBoolean(false)) {
            problems += FieldProblem("form.guarantee.ownerGuarantee", "Для этого продукта нужно поручительство собственника")
        }
        if (app.bkiConsentAt == null) {
            problems += FieldProblem("bkiConsent", "Нужно согласие на запрос в бюро кредитных историй")
        }
        if (!form.at("/confirmations/dataAccurate").asBoolean(false)) {
            problems += FieldProblem("form.confirmations.dataAccurate", "Подтвердите достоверность сведений")
        }
        return problems
    }

    private fun checkTerms(product: Product, app: Application, problems: MutableList<FieldProblem>) {
        val amount = app.amount
        if (amount == null) {
            problems += FieldProblem("amount", "Укажите сумму кредита")
        } else if (amount < product.minAmount || amount > product.maxAmount) {
            problems += FieldProblem("amount", "Сумма по продукту «${product.name}» — от ${rub(product.minAmount)} до ${rub(product.maxAmount)}")
        }
        val term = app.termMonths
        if (term == null) {
            problems += FieldProblem("termMonths", "Укажите срок кредита")
        } else if (term < product.minTermMonths || term > product.maxTermMonths) {
            problems += FieldProblem("termMonths", "Срок по продукту — от ${product.minTermMonths} до ${product.maxTermMonths} мес.")
        }
        val purpose = app.purpose
        if (purpose == null) {
            problems += FieldProblem("purpose", "Укажите, на что нужны деньги")
        } else if (purpose !in product.purposes) {
            problems += FieldProblem("purpose", "Продукт «${product.name}» не подходит для цели «${purpose.title}»")
        }
    }

    private fun estimate(product: Product?, app: Application): Estimate? {
        if (product == null || app.amount == null || app.termMonths == null) return null
        if (app.amount <= BigDecimal.ZERO || app.termMonths <= 0) return null
        val calc = productService.calculate(product, app.amount, app.termMonths)
        return Estimate(product.baseRate, calc.monthlyPayment.setScale(0, RoundingMode.HALF_UP),
            calc.overpayment.setScale(0, RoundingMode.HALF_UP), "Предварительный расчёт по базовой ставке")
    }

    private fun load(user: CurrentUser, id: UUID): Application {
        val app = applications.findById(id) ?: throw NotFoundException("Заявка")
        // Клиент видит только заявки своей компании; чужая заявка неотличима от несуществующей
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Заявка")
        return app
    }

    private fun requirePositive(amount: BigDecimal) {
        if (amount <= BigDecimal.ZERO) throw BadRequestException("BAD_AMOUNT", "Сумма должна быть больше нуля")
    }

    private fun requirePositiveTerm(term: Int) {
        if (term !in 1..120) throw BadRequestException("BAD_TERM", "Срок — от 1 до 120 месяцев")
    }

    private fun rub(value: BigDecimal) = "%,d ₽".format(java.util.Locale.US, value.setScale(0, RoundingMode.HALF_UP).toLong()).replace(',', ' ')

    companion object {
        private const val MAX_TEXT = 2000
    }
}

/** Типы событий и как они выглядят в таймлайне клиента. */
object EventTypes {
    const val DRAFT_CREATED = "DRAFT_CREATED"
    const val SUBMITTED = "SUBMITTED"
    const val CANCELLED = "CANCELLED"
    const val STATUS_CHANGED = "STATUS_CHANGED"

    fun clientTimelineItem(e: ApplicationEvent): TimelineItem? {
        val (title, description) = when (e.type) {
            DRAFT_CREATED -> "Черновик заявки создан" to null
            SUBMITTED -> "Заявка отправлена в банк" to "Начинаем проверку данных"
            CANCELLED -> "Заявка отозвана" to null
            STATUS_CHANGED -> "Статус: ${e.toStatus?.title}" to null
            else -> return null
        }
        val actor = when (e.actorType) {
            ActorType.CLIENT -> "Вы"
            ActorType.EMPLOYEE -> "Специалист банка"
            ActorType.SYSTEM -> "Кредитный конвейер"
        }
        return TimelineItem(e.id, e.type, title, description, e.createdAt, actor)
    }
}
