package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.backoffice.DossierCredit
import java.util.UUID

@Component
class DossierCreditQuery(private val assessment: DossierAssessmentQuery, private val scoring: DossierScoringQuery,
    private val contracts: DossierContractQuery) {
    fun read(id: UUID): DossierCredit = DossierCredit(assessment.read(id), scoring.read(id), contracts.read(id))
}
