package ru.smartcredit.api.backoffice

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role

/** Доступность действий в досье; выполнение команд по-прежнему проверяет переход и лимиты. */
@Component
class DossierActionPolicy {
    fun actions(app: Application, user: CurrentUser): DossierActions {
        val mayReview = app.status != ApplicationStatus.MANUAL_REVIEW ||
            user.role == Role.HEAD || app.assigneeId == user.id
        return DossierActions(
            canAssign = app.status == ApplicationStatus.MANUAL_REVIEW && app.assigneeId != user.id,
            canDecide = app.status == ApplicationStatus.MANUAL_REVIEW && mayReview,
            canRequestInfo = Transitions.allowed(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE) && mayReview,
            decisionLimit = if (user.role == Role.HEAD) null else EmployeeDecisionPolicy.ANALYST_LIMIT,
        )
    }
}
