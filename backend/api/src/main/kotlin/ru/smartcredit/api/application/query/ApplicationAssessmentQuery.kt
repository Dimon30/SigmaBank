package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.math.RoundingMode

/** Видимость решения, предложения и запроса данных в кабинете клиента. */
@Service
class ApplicationAssessmentQuery(
    private val assessments: CreditDecisionRepository,
    private val products: ProductRepository,
    private val json: Jsonb,
) {
    private val decisionVisible = setOf(
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.REJECTED, ApplicationStatus.OFFER_ACCEPTED,
        ApplicationStatus.SIGNED, ApplicationStatus.ISSUED, ApplicationStatus.DECLINED,
    )

    fun decision(app: Application): DecisionView? {
        if (app.status !in decisionVisible) return null
        val d = assessments.latestDecision(app.id) ?: return null
        val reasons = json.readList(d.reasons, Reason::class.java).map { it.clientText }.distinct()
        return DecisionView(d.outcome, d.clientMessage, reasons, d.createdAt)
    }

    fun offer(app: Application, requested: Product?): OfferView? {
        val o = assessments.latestOffer(app.id)?.takeIf { it.state != "WITHDRAWN" } ?: return null
        val product = products.findById(o.productId) ?: return null
        val total = o.monthlyPayment.multiply(BigDecimal(o.termMonths)).setScale(0, RoundingMode.HALF_UP)
        val changes = ClientOfferChanges.describe(app, requested, o, product)
        return OfferView(o.id, product.code, product.name, o.amount, o.termMonths, o.rate,
            o.monthlyPayment.setScale(0, RoundingMode.HALF_UP), total, total.subtract(o.amount), o.state, o.expiresAt, changes)
    }

    fun infoRequest(app: Application): InfoRequestView? {
        return assessments.latestInfoRequest(app.id)?.takeIf { app.status == ApplicationStatus.INFO_REQUESTED || it.state == "ANSWERED" }?.let {
            InfoRequestView(it.id, it.question, json.readList(it.requiredDocuments, String::class.java), it.state, it.answer,
                it.requestedBy == "EMPLOYEE", it.createdAt)
        }
    }
}
