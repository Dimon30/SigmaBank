package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.AssessmentInput
import java.time.LocalDate

import ru.smartcredit.api.assessment.*
/** Собирает четыре независимых раздела снимка оценки. */
@Component
class AssessmentInputProvider internal constructor(private val requests: AssessmentRequestQuery,
    private val businesses: AssessmentBusinessQuery, private val external: AssessmentExternalQuery,
    private val documents: AssessmentDocumentQuery) {
    fun build(app: Application, today: LocalDate = LocalDate.now()): AssessmentInput =
        AssessmentInput(requests.read(app), businesses.read(app, today), external.read(app), documents.read(app))
}
