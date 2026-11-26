package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.common.Jsonb

@Component
class DossierRecommendedOfferQuery(private val json: Jsonb) {
    fun read(snapshot: DossierDecisionSnapshot): OfferTerms? = snapshot.decisions.lastOrNull { it.decidedBy == "SYSTEM" }
        ?.let { json.tree(it.metrics).get("offer") }?.takeIf { it.isObject }?.let {
            json.mapper.treeToValue(it, OfferTerms::class.java)
        }
}
