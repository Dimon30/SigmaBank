package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.document.query.DocumentNamesQuery

@Service
class ApplicationInformationQuery(private val assessments: CreditDecisionRepository, private val json: Jsonb, private val documents: DocumentNamesQuery) {
    fun read(app: Application): InfoRequestView? {
        return assessments.latestInfoRequest(app.id)?.takeIf { app.status == ApplicationStatus.INFO_REQUESTED || it.state == "ANSWERED" }?.let {
            InfoRequestView(it.id, it.question, json.readList(it.requiredDocuments, String::class.java), it.state, it.answer,
                it.requestedBy == "EMPLOYEE", it.createdAt,
                InformationResponseState(app.status == ApplicationStatus.INFO_REQUESTED && it.state == "OPEN",
                    documents.uploadedFileNamesSince(app.id, it.createdAt).size))
        }
    }
}
