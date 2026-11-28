package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.UnprocessableException
import org.springframework.stereotype.Component
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ClientApplicationVisibility
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Отправка и отзыв: переход, событие и постановка в очередь в общей транзакции. */
@Component
internal class ApplicationSubmissionCommands(
    private val access: SubmissionAccess,
    private val validator: ApplicationSubmissionValidator,
    private val transitions: ApplicationTransitions,
    private val processQueue: ApplicationProcessQueue,
    private val idempotency: Idempotency,
    private val visibility: ClientApplicationVisibility,
) {
    fun submit(user: CurrentUser, id: UUID, idempotencyKey: String, expectedVersion: Long?) {
        visibility.requireForSubmission(user, id)
        if (!idempotency.claim(user.id, idempotencyKey, "submit:$id")) return
        val app = access.load(user, id, ApplicationStatus.SUBMITTED)
        if (expectedVersion != null && expectedVersion != app.version) {
            throw ConflictException("VERSION_CONFLICT", "Обновите заявку и проверьте актуальную версию")
        }
        val problems = validator.validate(app)
        if (problems.isNotEmpty()) {
            throw UnprocessableException("INCOMPLETE_APPLICATION", "Заполните обязательные поля заявки", problems)
        }
        transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED)
        processQueue.enqueueCheck(app.id)
    }

    fun cancel(user: CurrentUser, id: UUID) {
        val app = access.load(user, id, ApplicationStatus.CANCELLED)
        transitions.transition(app, ApplicationStatus.CANCELLED, ActorType.CLIENT, user, EventTypes.CANCELLED)
    }

}
