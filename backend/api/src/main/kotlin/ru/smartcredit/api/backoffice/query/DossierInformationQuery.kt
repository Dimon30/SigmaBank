package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.backoffice.InfoRequestBankView
import ru.smartcredit.api.common.Jsonb
import java.util.UUID

@Component
class DossierInformationQuery(private val assessments: CreditDecisionRepository, private val json: Jsonb) {
    fun read(id: UUID): InfoRequestBankView? = assessments.latestInfoRequest(id)?.let {
        InfoRequestBankView(it.question, json.readList(it.requiredDocuments, String::class.java),
            if (it.requestedBy == "EMPLOYEE") "Специалист" else "Конвейер", it.state, it.answer, it.createdAt, it.answeredAt)
    }
}
