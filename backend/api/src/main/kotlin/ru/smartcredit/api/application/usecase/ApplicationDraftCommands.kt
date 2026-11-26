package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.DraftChanges
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.ProductService
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Создание и автосохранение черновика внутри транзакции ApplicationService. */
@Component
internal class ApplicationDraftCommands(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val productService: ProductService,
    private val json: Jsonb,
    private val access: ApplicationAccess,
) {
    fun createDraft(user: CurrentUser, request: CreateDraftRequest): UUID {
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
        return app.id
    }

    fun updateDraft(user: CurrentUser, id: UUID, expectedVersion: Long, r: UpdateDraftRequest) {
        val app = access.load(user, id)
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
    }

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

    companion object { private const val MAX_TEXT = 2000 }
}
