package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ConflictException
import java.util.UUID
import ru.smartcredit.api.document.DocumentPermissionRepository

/** Назначение специалиста внутри транзакции BankService. */
@Component
internal class BankAssignmentCommand(
    private val access: BankApplicationAccess,
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val documentPermissions: DocumentPermissionRepository,
    private val users: UserRepository,
) {
    fun assign(user: CurrentUser, id: UUID, assigneeId: UUID = user.id) {
        val app = access.load(id)
        if (app.status != ApplicationStatus.MANUAL_REVIEW) throw ConflictException("NOT_IN_REVIEW", "Взять в работу можно только заявку на ручном рассмотрении")
        if (user.role == Role.UNDERWRITER && app.assigneeId == user.id) return
        if (user.role == Role.HEAD && !documentPermissions.inHeadPortfolio(app.companyId, user.id)) {
            throw ru.smartcredit.api.common.NotFoundException("Заявка не найдена")
        }
        if (user.role == Role.UNDERWRITER && assigneeId != user.id) {
            throw ru.smartcredit.api.common.NotFoundException("Заявка не найдена")
        }
        if (assigneeId != user.id) documentPermissions.requireRole(assigneeId, Role.UNDERWRITER)
        if (user.role == Role.UNDERWRITER && app.assigneeId != null && app.assigneeId != user.id) {
            throw ru.smartcredit.api.common.NotFoundException("Заявка не найдена")
        }
        if (user.role == Role.UNDERWRITER) {
            if (!applications.claimManualReview(id, assigneeId)) {
                throw ConflictException("ALREADY_ASSIGNED", "Заявку уже взял в работу другой сотрудник")
            }
        } else {
            applications.assign(id, assigneeId)
        }
        documentPermissions.revokeAllApplicationGrants(id)
        val assigneeName = users.findById(assigneeId)?.fullName ?: user.name
        events.append(app, EventTypes.ASSIGNED, ActorType.EMPLOYEE, user.id, user.name, payload = mapOf("assignee" to assigneeName))
    }
}
