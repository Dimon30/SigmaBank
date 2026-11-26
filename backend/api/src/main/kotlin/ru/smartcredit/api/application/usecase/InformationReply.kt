package ru.smartcredit.api.application.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.application.InformationReplyRules
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.document.query.DocumentNamesQuery
import java.util.UUID

@Component
internal class InformationReply(private val assessments: CreditDecisionRepository, private val documents: DocumentNamesQuery) {
    fun record(applicationId: UUID, answer: String): Long {
        val request = assessments.latestInfoRequest(applicationId)?.takeIf { it.state == "OPEN" }
            ?: throw ConflictException("NO_OPEN_REQUEST", "Нет открытого запроса информации")
        val attached = documents.uploadedFileNamesSince(applicationId, request.createdAt)
        val text = listOfNotNull(answer.trim().takeIf { it.length >= InformationReplyRules.MIN_LENGTH },
            attached.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Приложены документы: ")).joinToString("\n")
        if (text.isEmpty()) throw BadRequestException("EMPTY_ANSWER", "Напишите ответ или приложите документы")
        assessments.answerInfoRequest(request.id, text.take(InformationReplyRules.MAX_LENGTH))
        return request.id
    }
}
