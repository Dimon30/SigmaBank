package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Чтение контекста, кредитных сведений и истории в транзакции вызывающего сценария. */
@Service
class ApplicationQueryService(private val context: ApplicationContextQuery, private val credit: ApplicationCreditQuery,
    private val timeline: ApplicationTimelineQuery) {
    fun view(user: CurrentUser, id: UUID): ApplicationView {
        val context = context.read(user, id)
        return ApplicationView(context.details, context.terms, credit.read(context.subject), context.documents, timeline.read(id))
    }
}
