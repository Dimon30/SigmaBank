package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.DraftChanges
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.application.query.ApplicationSummary
import ru.smartcredit.api.application.query.ApplicationView
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentQueryService
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.product.ProductService
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Service
class ApplicationService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val productService: ProductService,
    private val idempotency: Idempotency,
    private val json: Jsonb,
    private val assessments: AssessmentRepository,
    private val processQueue: ApplicationProcessQueue,
    private val documents: DocumentQueryService,
    private val transitions: ApplicationTransitions,
    private val submissionValidator: ApplicationSubmissionValidator,
    private val queries: ApplicationQueryService,
    private val access: ApplicationAccess,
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
        val form = mergedDraftForm(app.form, r.form)
        val changes = DraftChanges(
            productId = productId,
            amount = if (r.clearAmount) null else r.amount?.also(::requirePositive) ?: app.amount,
            termMonths = r.termMonths?.also(::requirePositiveTerm) ?: app.termMonths,
            purpose = r.purpose ?: app.purpose,
            purposeDescription = r.purposeDescription?.take(MAX_TEXT) ?: app.purposeDescription,
            form = form,
            bkiConsentAt = consentTimestamp(r.bkiConsent, app.bkiConsentAt),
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
        processQueue.enqueueCheck(app.id)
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
        val attached = documents.uploadedFileNamesSince(app.id, request.createdAt)
        val text = listOfNotNull(
            answer.trim().takeIf { it.length >= 2 },
            attached.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Приложены документы: "),
        ).joinToString("\n")
        if (text.isEmpty()) throw BadRequestException("EMPTY_ANSWER", "Напишите ответ или приложите документы")
        assessments.answerInfoRequest(request.id, text.take(MAX_TEXT))
        transition(app, ApplicationStatus.CHECKING, ActorType.CLIENT, user, EventTypes.INFO_PROVIDED,
            mapOf("infoRequestId" to request.id))
        processQueue.enqueueCheck(app.id)
        return view(user, id)
    }

    @Transactional
    fun cancel(user: CurrentUser, id: UUID): ApplicationView {
        val app = load(user, id)
        Transitions.check(app.status, ApplicationStatus.CANCELLED, ActorType.CLIENT)
        transition(app, ApplicationStatus.CANCELLED, ActorType.CLIENT, user, EventTypes.CANCELLED)
        return view(user, id)
    }

    fun list(user: CurrentUser): List<ApplicationSummary> = queries.list(user)

    fun view(user: CurrentUser, id: UUID): ApplicationView = queries.view(user, id)

    /** Переход статуса и событие — в одной транзакции (вызывающий метод транзакционный). */
    fun transition(app: Application, to: ApplicationStatus, actor: ActorType, user: CurrentUser?, eventType: String,
                   payload: Map<String, Any?> = emptyMap()) {
        transitions.transition(app, to, actor, user, eventType, payload)
    }

    /** Проверка полноты перед отправкой: список полей с понятными сообщениями. */
    fun validateForSubmit(app: Application): List<FieldProblem> {
        return submissionValidator.validate(app)
    }

    private fun load(user: CurrentUser, id: UUID): Application = access.load(user, id)

    private fun mergedDraftForm(stored: String, patch: JsonNode?): String {
        val current = json.tree(stored) as ObjectNode
        return json.write(patch?.let { json.merge(current, it) } ?: current)
    }

    /** Отсутствие поля сохраняет согласие; false отзывает его, повторное true сохраняет исходное время. */
    private fun consentTimestamp(requested: Boolean?, previous: OffsetDateTime?): OffsetDateTime? = when (requested) {
        true -> previous ?: OffsetDateTime.now()
        false -> null
        null -> previous
    }

    private fun requirePositive(amount: BigDecimal) {
        if (amount <= BigDecimal.ZERO) throw BadRequestException("BAD_AMOUNT", "Сумма должна быть больше нуля")
    }

    private fun requirePositiveTerm(term: Int) {
        if (term !in 1..120) throw BadRequestException("BAD_TERM", "Срок — от 1 до 120 месяцев")
    }

    companion object {
        private const val MAX_TEXT = 2000
    }
}

