package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.backoffice.DecisionBankView
import ru.smartcredit.api.backoffice.DossierOffer
import ru.smartcredit.api.backoffice.InfoRequestBankView
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.ProductRepository
import java.util.UUID

data class DossierAssessmentView(val decisions: List<DecisionBankView>, val recommendedOffer: OfferTerms?, val offer: DossierOffer?, val infoRequest: InfoRequestBankView?)

@Service
class DossierAssessmentQuery(private val assessments: CreditDecisionRepository, private val users: UserRepository,
    private val products: ProductRepository, private val json: Jsonb) {
    fun read(id: UUID): DossierAssessmentView {
        val decisions = assessments.decisions(id)
        val latestSystem = decisions.lastOrNull { it.decidedBy == "SYSTEM" }
        val recommended = latestSystem?.let { json.tree(it.metrics).get("offer") }?.takeIf { it.isObject }?.let {
            json.mapper.treeToValue(it, OfferTerms::class.java)
        }
        val employeeNames = decisions.mapNotNull { it.employeeId }.distinct().associateWith { users.findById(it)?.fullName }
        val offer = assessments.latestOffer(id)?.takeIf { it.state != "WITHDRAWN" }
        val info = assessments.latestInfoRequest(id)

        return DossierAssessmentView(
            decisions = decisions.map {
                DecisionBankView(it.id, it.outcome, it.decidedBy, it.employeeId?.let(employeeNames::get), it.policyVersion,
                    it.recommendation, json.readList(it.reasons, Reason::class.java), it.clientMessage, json.tree(it.metrics),
                    it.comment, it.createdAt)
            },
            recommendedOffer = recommended,
            offer = offer?.let { o ->
                DossierOffer(products.findById(o.productId)?.name ?: "—", o.amount, o.termMonths, o.rate, o.monthlyPayment, o.state, o.expiresAt)
            },
            infoRequest = info?.let {
                InfoRequestBankView(it.question, json.readList(it.requiredDocuments, String::class.java),
                    if (it.requestedBy == "EMPLOYEE") "Специалист" else "Конвейер", it.state, it.answer, it.createdAt, it.answeredAt)
            },
        )
    }
}
