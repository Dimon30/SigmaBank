package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.backoffice.DecisionBankView
import ru.smartcredit.api.common.Jsonb

@Component
class DossierDecisionHistoryQuery(private val json: Jsonb) {
    fun read(snapshot: DossierDecisionSnapshot): List<DecisionBankView> = snapshot.decisions.map {
        DecisionBankView(it.id, it.outcome, it.decidedBy, it.employeeId?.let(snapshot.employeeNames::get), it.policyVersion,
            it.recommendation, json.readList(it.reasons, Reason::class.java), it.clientMessage, json.tree(it.metrics),
            it.comment, it.createdAt)
    }
}
