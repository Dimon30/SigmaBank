package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.UnprocessableException
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Отправка и отзыв: переход, событие и постановка в очередь в общей транзакции. */
@Component
internal class ApplicationSubmissionCommands(
    private val access: ApplicationAccess,
    private val validator: ApplicationSubmissionValidator,
    private val transitions: ApplicationTransitions,
    private val processQueue: ApplicationProcessQueue,
    private val idempotency: Idempotency,
) {
    fun submit(user: CurrentUser, id: UUID, idempotencyKey: String) {
        if (!idempotency.claim(user.id, idempotencyKey, "submit:$id")) return
        val app = access.load(user, id)
        Transitions.check(app.status, ApplicationStatus.SUBMITTED, ActorType.CLIENT)
        val problems = validator.validate(app)
        if (problems.isNotEmpty()) {
            throw UnprocessableException("INCOMPLETE_APPLICATION", "Заполните обязательные поля заявки", problems)
        }
        transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED)
        processQueue.enqueueCheck(app.id)
    }

    fun cancel(user: CurrentUser, id: UUID) {
        val app = access.load(user, id)
        Transitions.check(app.status, ApplicationStatus.CANCELLED, ActorType.CLIENT)
        transitions.transition(app, ApplicationStatus.CANCELLED, ActorType.CLIENT, user, EventTypes.CANCELLED)
    }

}
