package ru.smartcredit.api.salesagent

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.DraftChanges
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.product.CreditInputPolicy
import java.math.BigDecimal
import java.util.UUID

@Service
class SalesAgentDrafts(
    private val applications: ApplicationRepository,
    private val portfolio: SalesPortfolio,
    private val grants: SalesGrantStore,
    private val events: EventRepository,
) {
    @Transactional
    fun update(user: CurrentUser, id: UUID, patch: SalesDraftPatch): SalesCard {
        val app = editable(user, id, patch.version)
        validate(patch)
        val changes = DraftChanges(app.productId, patch.amount ?: app.amount, patch.termMonths ?: app.termMonths,
            app.purpose, patch.purposeDescription?.trim() ?: app.purposeDescription, app.form, app.bkiConsentAt)
        if (!applications.updateDraft(id, patch.version, changes)) {
            throw ConflictException("VERSION_CONFLICT", "Обновите заявку и проверьте актуальную версию")
        }
        val fields = listOfNotNull(patch.amount?.let { "amount" }, patch.termMonths?.let { "termMonths" },
            patch.purposeDescription?.let { "purposeDescription" })
        events.append(app, EventTypes.SALES_DRAFT_UPDATED, ActorType.SALES_AGENT, user.id, user.name,
            payload = mapOf("fields" to fields, "version" to app.version + 1))
        return portfolio.card(user, id)
    }

    @Transactional
    fun handoff(user: CurrentUser, id: UUID, version: Long): SalesCard {
        val app = editable(user, id, version)
        grants.setPhase(id, SalesPhase.REVIEW, null)
        grants.bumpVersion(id)
        events.append(app, EventTypes.SALES_DRAFT_HANDED_OFF, ActorType.SALES_AGENT, user.id, user.name,
            payload = mapOf("version" to app.version + 1))
        return portfolio.card(user, id)
    }

    private fun editable(user: CurrentUser, id: UUID, expected: Long): Application {
        user.requireRole(Role.SALES_AGENT)
        // Получаем блокировку только на предоставленную заявку, затем перепроверяем актуальность разрешения.
        portfolio.card(user, id)
        val app = applications.lockById(id) ?: throw NotFoundException("Заявка недоступна")
        val card = portfolio.card(user, id)
        if (!card.canEdit) throw ConflictException("AGENT_READ_ONLY", "Черновик передан клиенту или уже отправлен в банк")
        checkVersion(app.version, expected)
        return app
    }

    private fun validate(patch: SalesDraftPatch) {
        if (patch.amount == null && patch.termMonths == null && patch.purposeDescription == null) {
            throw BadRequestException("EMPTY_PATCH", "Укажите сумму, срок или описание цели")
        }
        patch.amount?.let {
            if (it < BigDecimal.ONE || it > BigDecimal(CreditInputPolicy.MAX_AMOUNT) || it.stripTrailingZeros().scale() > 2) {
                throw BadRequestException("BAD_AMOUNT", "Введите сумму от 1 до 500 000 000 ₽ с точностью до копеек")
            }
        }
        if (patch.termMonths != null && patch.termMonths !in 1..CreditInputPolicy.MAX_TERM_MONTHS) {
            throw BadRequestException("BAD_TERM", "Срок — от 1 до 120 месяцев")
        }
        if ((patch.purposeDescription?.length ?: 0) > 2000) {
            throw BadRequestException("BAD_DESCRIPTION", "Сократите описание цели до 2000 символов")
        }
    }
}
