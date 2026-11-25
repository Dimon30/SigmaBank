package ru.smartcredit.api.application

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.conveyor.ConveyorProperties
import ru.smartcredit.api.conveyor.Stage
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentService
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.conveyor.TaskRepository
import ru.smartcredit.api.product.ScheduleRow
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
import java.time.Duration
import ru.smartcredit.api.observability.RuntimeMetrics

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
    val clearAmount: Boolean = false,
    val termMonths: Int? = null,
    val purpose: Purpose? = null,
    val purposeDescription: String? = null,
    val form: JsonNode? = null,
    val bkiConsent: Boolean? = null,
)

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

data class InfoResponseRequest(val answer: String)

data class SignRequest(val password: String)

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

@Service
class ApplicationService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val products: ProductRepository,
    private val productService: ProductService,
    private val idempotency: Idempotency,
    private val json: Jsonb,
    private val assessments: AssessmentRepository,
    private val tasks: TaskRepository,
    private val conveyor: ConveyorProperties,
    private val contracts: ContractRepository,
    private val documents: DocumentService,
    private val documentRepository: DocumentRepository,
    private val metrics: RuntimeMetrics,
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
            amount = if (r.clearAmount) null else r.amount?.also(::requirePositive) ?: app.amount,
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
        tasks.enqueue(app.id, Stage.CHECK, conveyor.stageDelay)
        return view(user, id)
    }

    @Transactional
    fun acceptOffer(user: CurrentUser, id: UUID, idempotencyKey: String): ApplicationView {
        if (!idempotency.claim(user.id, idempotencyKey, "accept:$id")) return view(user, id)
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.OFFER_ACCEPTED, ActorType.CLIENT)
        val offer = assessments.latestOffer(app.id)?.takeIf { it.state == "ACTIVE" }
            ?: throw ConflictException("NO_ACTIVE_OFFER", "Нет действующего предложения")
        if (offer.expiresAt.isBefore(OffsetDateTime.now())) {
            assessments.setOfferState(offer.id, "ACTIVE", "EXPIRED")
            throw ConflictException("OFFER_EXPIRED", "Срок действия предложения истёк — подайте заявку заново")
        }
        assessments.setOfferState(offer.id, "ACTIVE", "ACCEPTED")
        transition(app, ApplicationStatus.OFFER_ACCEPTED, ActorType.CLIENT, user, EventTypes.OFFER_ACCEPTED,
            mapOf("offerId" to offer.id, "amount" to offer.amount, "termMonths" to offer.termMonths, "rate" to offer.rate))
        return view(user, id)
    }

    @Transactional
    fun declineOffer(user: CurrentUser, id: UUID): ApplicationView {
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.DECLINED, ActorType.CLIENT)
        assessments.latestOffer(app.id)?.takeIf { it.state == "ACTIVE" }?.let { assessments.setOfferState(it.id, "ACTIVE", "DECLINED") }
        transition(app, ApplicationStatus.DECLINED, ActorType.CLIENT, user, EventTypes.OFFER_DECLINED)
        return view(user, id)
    }

    /** Ответ на запрос банка: заявка возвращается на проверку и снова проходит конвейер. */
    @Transactional
    fun answerInfoRequest(user: CurrentUser, id: UUID, answer: String): ApplicationView {
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.CHECKING, ActorType.CLIENT)
        val request = assessments.latestInfoRequest(app.id)?.takeIf { it.state == "OPEN" }
            ?: throw ConflictException("NO_OPEN_REQUEST", "Нет открытого запроса информации")
        // Ответ — текст, приложенные после запроса документы или и то и другое
        val attached = documentRepository.listByApplication(app.id).filter { !it.createdAt.isBefore(request.createdAt) }
        val text = listOfNotNull(
            answer.trim().takeIf { it.length >= 2 },
            attached.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Приложены документы: ") { it.fileName },
        ).joinToString("\n")
        if (text.isEmpty()) throw BadRequestException("EMPTY_ANSWER", "Напишите ответ или приложите документы")
        assessments.answerInfoRequest(request.id, text.take(MAX_TEXT))
        transition(app, ApplicationStatus.CHECKING, ActorType.CLIENT, user, EventTypes.INFO_PROVIDED,
            mapOf("infoRequestId" to request.id))
        tasks.enqueue(app.id, Stage.CHECK, conveyor.stageDelay)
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
            timeline = events.listByApplication(app.id).mapNotNull(EventTypes::clientTimelineItem),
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

    /** Переход статуса и событие — в одной транзакции (вызывающий метод транзакционный). */
    fun transition(app: Application, to: ApplicationStatus, actor: ActorType, user: CurrentUser?, eventType: String,
                   payload: Map<String, Any?> = emptyMap()) {
        Transitions.check(app.status, to, actor)
        if (!applications.updateStatus(app.id, app.version, to)) {
            throw ConflictException("VERSION_CONFLICT", "Заявку уже изменили — обновите страницу")
        }
        events.append(app, eventType, actor, user?.id, user?.name, app.status, to, payload)
        val now = OffsetDateTime.now()
        metrics.committed {
            metrics.duration("conveyor.status.residence", app.status.name, Duration.between(app.updatedAt, now))
            if (actor == ActorType.SYSTEM && to in setOf(ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER,
                    ApplicationStatus.REJECTED, ApplicationStatus.INFO_REQUESTED, ApplicationStatus.MANUAL_REVIEW)) {
                app.submittedAt?.let { metrics.duration("conveyor.application.total", to.name, Duration.between(it, now)) }
                metrics.automaticCycle(app.id, to.name, now)
            }
        }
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
        val app = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")
        // Клиент видит только заявки своей компании; чужая заявка неотличима от несуществующей
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Заявка не найдена")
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
    const val SOURCES_COLLECTED = "SOURCES_COLLECTED"
    const val SOURCE_RETRY = "SOURCE_RETRY"
    const val SCORING_COMPLETED = "SCORING_COMPLETED"
    const val INFO_PROVIDED = "INFO_PROVIDED"
    const val OFFER_ACCEPTED = "OFFER_ACCEPTED"
    const val OFFER_DECLINED = "OFFER_DECLINED"
    const val CONTRACT_SIGNED = "CONTRACT_SIGNED"
    const val ASSIGNED = "ASSIGNED"
    const val DOCUMENT_UPLOADED = "DOCUMENT_UPLOADED"
    const val DOCUMENT_REMOVED = "DOCUMENT_REMOVED"

    private val STATUS_TITLES = mapOf(
        ApplicationStatus.CHECKING to "Проверяем данные заявки",
        ApplicationStatus.ENRICHMENT to "Запрашиваем сведения из реестров и бюро кредитных историй",
        ApplicationStatus.SCORING to "Оцениваем заявку",
        ApplicationStatus.MANUAL_REVIEW to "Заявку рассматривает специалист",
        ApplicationStatus.INFO_REQUESTED to "Банку нужны данные",
        ApplicationStatus.APPROVED to "Решение: кредит одобрен",
        ApplicationStatus.COUNTER_OFFER to "Решение: банк предлагает другие условия",
        ApplicationStatus.REJECTED to "Решение: отказ",
        ApplicationStatus.SIGNED to "Договор подписан",
        ApplicationStatus.ISSUED to "Кредит выдан",
    )

    private val MAPPER = tools.jackson.databind.json.JsonMapper.builder().build()

    private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен")

    fun clientTimelineItem(e: ApplicationEvent): TimelineItem? {
        val payload = runCatching { MAPPER.readTree(e.payload) }.getOrNull()
        fun text(field: String) = payload?.get(field)?.takeIf { it.isString }?.asString()
        val (title, description) = when (e.type) {
            DRAFT_CREATED -> "Черновик заявки создан" to null
            SUBMITTED -> "Заявка отправлена в банк" to "Начинаем проверку данных"
            CANCELLED -> "Заявка отозвана" to null
            STATUS_CHANGED -> (STATUS_TITLES[e.toStatus] ?: return null) to text("message")
            SOURCES_COLLECTED -> "Сведения получены" to payload?.get("sources")?.joinToString(", ") {
                "${it.get("title").asString()} — ${SOURCE_STATUS[it.get("status").asString()] ?: it.get("status").asString()}"
            }
            SOURCE_RETRY -> "Источник отвечает с задержкой — повторяем запрос" to payload?.let {
                "${it.get("sources").joinToString { s -> s.asString() }}: повтор через ${it.get("nextInSeconds").asInt()} с " +
                    "(попытка ${it.get("attempt").asInt()} из ${it.get("maxAttempts").asInt()})"
            }
            INFO_PROVIDED -> "Вы ответили на запрос банка" to "Заявка снова на проверке"
            OFFER_ACCEPTED -> "Вы приняли предложение" to "Осталось подписать договор"
            OFFER_DECLINED -> "Вы отказались от предложения" to null
            CONTRACT_SIGNED -> "Вы подписали договор ${text("contractNumber").orEmpty()}" to "Простая электронная подпись, идентификатор ${text("signatureId").orEmpty()}"
            ASSIGNED -> "Заявку взял в работу специалист банка" to null
            DOCUMENT_UPLOADED -> "Вы приложили документ ${text("fileName").orEmpty()}" to documentNote(payload)
            DOCUMENT_REMOVED -> "Вы удалили документ ${text("fileName").orEmpty()}" to null
            else -> return null
        }
        val actor = when (e.actorType) {
            ActorType.CLIENT -> "Вы"
            ActorType.EMPLOYEE -> "Специалист банка"
            ActorType.SYSTEM -> "Кредитный конвейер"
        }
        return TimelineItem(e.id, e.type, title, description, e.createdAt, actor)
    }

    /** «Декларация по УСН за 2025 г. — распознан» по полезной нагрузке события загрузки. */
    fun documentNote(payload: JsonNode?): String? {
        val kind = payload?.get("kindTitle")?.takeIf { it.isString }?.asString()
        val year = payload?.get("year")?.takeIf { it.isNumber }?.asInt()
        val status = when (payload?.get("status")?.takeIf { it.isString }?.asString()) {
            "RECOGNIZED" -> "распознан"
            "UNRECOGNIZED" -> "показатели не найдены"
            "FAILED" -> "файл не удалось прочитать"
            else -> null
        }
        return listOfNotNull(kind?.let { k -> year?.let { "$k за $it г." } ?: k }, status).joinToString(" — ").ifEmpty { null }
    }
}
