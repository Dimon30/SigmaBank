package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.Transitions
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Ответ текстом или новыми документами и повторная проверка в общей транзакции. */
@Component
internal class ApplicationInformationCommands(
    private val access: ApplicationAccess,
    private val replies: InformationReply,
    private val transitions: ApplicationTransitions,
    private val processQueue: ApplicationProcessQueue,
) {
    fun answerInfoRequest(user: CurrentUser, id: UUID, answer: String) {
        val app = access.load(user, id)
        Transitions.check(app.status, ApplicationStatus.CHECKING, ActorType.CLIENT)
        val requestId = replies.record(app.id, answer)
        transitions.transition(app, ApplicationStatus.CHECKING, ActorType.CLIENT, user, EventTypes.INFO_PROVIDED,
            mapOf("infoRequestId" to requestId))
        processQueue.enqueueCheck(app.id)
    }

}
