package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.query.DocumentEvidenceQuery
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.fns.Okved
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period

import ru.smartcredit.api.assessment.*
/** Собирает четыре независимых раздела снимка оценки. */
@Component
class AssessmentInputProvider internal constructor(private val requests: AssessmentRequestQuery,
    private val businesses: AssessmentBusinessQuery, private val external: AssessmentExternalQuery,
    private val documents: AssessmentDocumentQuery) {
    fun build(app: Application, today: LocalDate = LocalDate.now()): AssessmentInput =
        AssessmentInput(requests.read(app), businesses.read(app, today), external.read(app), documents.read(app))
}
