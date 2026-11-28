package ru.smartcredit.api.salesagent

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

@Service
class ClientSalesGrants(
    private val applications: ApplicationRepository,
    private val grants: SalesGrantStore,
    private val users: UserRepository,
    private val events: EventRepository,
) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun get(user: CurrentUser, id: UUID): ClientSalesAccess {
        val app = owned(user, id, lock = false)
        return ClientSalesAccess(grants.active(id), app.version)
    }

    @Transactional
    fun grant(user: CurrentUser, id: UUID, login: String): ClientSalesAccess {
        val app = owned(user, id)
        app.requireDraft()
        val agent = users.findByLogin(login.trim().takeIf { it.length in 1..64 }
            ?: throw BadRequestException("BAD_LOGIN", "Введите логин агента"))
            ?.takeIf { it.role == Role.SALES_AGENT } ?: throw NotFoundException("Агент с таким логином не найден")
        val existing = grants.active(id)
        if (existing?.agentLogin == agent.login) return ClientSalesAccess(existing, app.version)
        if (existing != null) throw ConflictException("AGENT_ALREADY_ASSIGNED", "Сначала отзовите доступ действующего агента")
        grants.grant(id, agent.id, user.id)
        grants.bumpVersion(id)
        events.append(app, EventTypes.SALES_AGENT_GRANTED, ActorType.CLIENT, user.id, user.name,
            payload = mapOf("agentId" to agent.id, "agentName" to agent.fullName))
        return ClientSalesAccess(grants.active(id), app.version + 1)
    }

    @Transactional
    fun revoke(user: CurrentUser, id: UUID): ClientSalesAccess {
        val app = owned(user, id)
        val grant = grants.active(id) ?: return ClientSalesAccess(null, app.version)
        grants.remove(id)
        // После подачи доступ только на чтение. Отзыв не меняет версию, с которой работает банковский конвейер.
        val version = if (app.status == ApplicationStatus.DRAFT) {
            grants.bumpVersion(id)
            app.version + 1
        } else app.version
        events.append(app, EventTypes.SALES_AGENT_REVOKED, ActorType.CLIENT, user.id, user.name,
            payload = mapOf("agentLogin" to grant.agentLogin, "agentName" to grant.agentName))
        return ClientSalesAccess(null, version)
    }

    @Transactional
    fun returnDraft(user: CurrentUser, id: UUID, request: ReturnDraftRequest): ClientSalesAccess {
        val app = owned(user, id)
        app.requireDraft()
        checkVersion(app.version, request.version)
        val grant = grants.active(id) ?: throw NotFoundException("Доступ агента завершён")
        if (grant.phase != SalesPhase.REVIEW) throw ConflictException("NOT_IN_REVIEW", "Черновик уже у агента")
        val comment = request.comment.trim()
        if (comment.length !in 1..2000) throw BadRequestException("BAD_COMMENT", "Укажите, что исправить, в пределах 2000 символов")
        grants.setPhase(id, SalesPhase.EDITING, comment)
        grants.bumpVersion(id)
        events.append(app, EventTypes.SALES_DRAFT_RETURNED, ActorType.CLIENT, user.id, user.name, payload = mapOf("message" to comment))
        return ClientSalesAccess(grant.copy(phase = SalesPhase.EDITING, comment = comment), app.version + 1)
    }

    private fun owned(user: CurrentUser, id: UUID, lock: Boolean = true): Application {
        user.requireRole(Role.CLIENT)
        val app = if (lock) applications.lockById(id) else applications.findById(id)
        return app?.takeIf { it.applicantId == user.id && it.companyId == user.companyId }
            ?: throw NotFoundException("Заявка недоступна")
    }
}

internal fun Application.requireDraft() {
    if (status != ApplicationStatus.DRAFT) throw ConflictException("NOT_DRAFT", "Изменение доступно только в черновике")
}
