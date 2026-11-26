package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.backoffice.DossierAssessmentView
import java.util.UUID

@Component
class DossierAssessmentQuery(private val snapshots: DossierDecisionSnapshotQuery,
    private val history: DossierDecisionHistoryQuery, private val recommendation: DossierRecommendedOfferQuery,
    private val offers: DossierOfferQuery, private val information: DossierInformationQuery) {
    fun read(id: UUID): DossierAssessmentView {
        val snapshot = snapshots.read(id)
        val offer = offers.read(id)
        val info = information.read(id)
        return DossierAssessmentView(history.read(snapshot), recommendation.read(snapshot), offer, info)
    }
}
