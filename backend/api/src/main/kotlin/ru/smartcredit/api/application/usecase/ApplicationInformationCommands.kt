package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.document.query.DocumentQueryService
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
    private val assessments: CreditDecisionRepository,
    private val documents: DocumentQueryService,
    private val transitions: ApplicationTransitions,
    private val processQueue: ApplicationProcessQueue,
) {
    fun answerInfoRequest(user: CurrentUser, id: UUID, answer: String) {
        val app = access.load(user, id)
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
        transitions.transition(app, ApplicationStatus.CHECKING, ActorType.CLIENT, user, EventTypes.INFO_PROVIDED,
            mapOf("infoRequestId" to request.id))
        processQueue.enqueueCheck(app.id)
    }

    companion object { private const val MAX_TEXT = 2000 }
}
