package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import java.util.UUID

/** Назначение специалиста внутри транзакции BankService. */
@Component
internal class BankAssignmentCommand(
    private val access: BankApplicationAccess,
    private val applications: ApplicationRepository,
    private val events: EventRepository,
) {
    fun assign(user: CurrentUser, id: UUID) {
        val app = access.load(id)
        if (app.status != ApplicationStatus.MANUAL_REVIEW) throw ConflictException("NOT_IN_REVIEW", "Взять в работу можно только заявку на ручном рассмотрении")
        applications.assign(id, user.id)
        events.append(app, EventTypes.ASSIGNED, ActorType.EMPLOYEE, user.id, user.name, payload = mapOf("assignee" to user.name))
    }
}
