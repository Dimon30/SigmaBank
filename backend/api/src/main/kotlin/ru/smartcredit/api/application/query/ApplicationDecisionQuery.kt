package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.common.Jsonb

@Service
class ApplicationDecisionQuery(private val assessments: CreditDecisionRepository, private val json: Jsonb) {
    private val decisionVisible = setOf(
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.REJECTED, ApplicationStatus.OFFER_ACCEPTED,
        ApplicationStatus.SIGNED, ApplicationStatus.ISSUED, ApplicationStatus.DECLINED,
    )

    fun read(app: Application): DecisionView? {
        if (app.status !in decisionVisible) return null
        val d = assessments.latestDecision(app.id) ?: return null
        val reasons = json.readList(d.reasons, Reason::class.java).map { it.clientText }.distinct()
        return DecisionView(d.outcome, d.clientMessage, reasons, d.createdAt)
    }
}
