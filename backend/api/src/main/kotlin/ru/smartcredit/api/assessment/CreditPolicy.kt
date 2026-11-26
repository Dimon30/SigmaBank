package ru.smartcredit.api.assessment

import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

enum class Outcome { APPROVED, COUNTER_OFFER, REJECTED, INFO_REQUESTED, MANUAL_REVIEW }

/** Причина решения: формулировка для аналитика и простыми словами — для клиента. */
data class Reason(val code: String, val title: String, val clientText: String)

data class OfferTerms(
    val productCode: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
)

data class InfoRequestDraft(val reasonCode: String, val question: String, val requiredDocuments: List<String>)

data class PolicyDecision(
    val outcome: Outcome,
    val reasons: List<Reason>,
    val clientMessage: String,
    val offer: OfferTerms?,
    val infoRequest: InfoRequestDraft?,
    /** Для ручного рассмотрения — какое решение предложила бы система. */
    val recommendation: Outcome?,
    val metrics: Map<String, Any?>,
)

/** Последовательность правил кредитной политики; версия сохраняется в каждом решении. */
object CreditPolicy {
    const val VERSION = "policy-v1"
    val MAX_DEBT_LOAD = CreditPolicyBounds.MAX_DEBT_LOAD
    fun decide(i: AssessmentInput, product: Product, score: ScoreResult): PolicyDecision =
        CreditPolicyRules.decide(CreditPolicyPreparation.prepare(i, product, score))
}
