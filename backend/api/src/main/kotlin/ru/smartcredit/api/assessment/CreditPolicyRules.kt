package ru.smartcredit.api.assessment

import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

import ru.smartcredit.api.assessment.CreditPolicyBounds.MAX_DEBT_LOAD
import ru.smartcredit.api.assessment.CreditPolicyBounds.MC
import ru.smartcredit.api.assessment.CreditPolicyBounds.STEP
import ru.smartcredit.api.common.MoneyFormat.rub

internal data class CreditPolicyContext(
    val input: AssessmentInput, val product: Product, val score: ScoreResult,
    val rate: BigDecimal, val monthlyRevenue: BigDecimal, val existing: BigDecimal,
    val metrics: MutableMap<String, Any?>,
)
internal data class RequestedCapacity(val payment: BigDecimal, val load: BigDecimal)
internal data class CounterCapacity(val maxPayment: BigDecimal, val reason: Reason)
internal object CreditPolicyBounds {
    val MAX_DEBT_LOAD = BigDecimal("0.25")
    val MC = MathContext.DECIMAL64
    val STEP = BigDecimal(10_000)
}
internal object CreditPolicyPreparation {
    fun prepare(i: AssessmentInput, product: Product, score: ScoreResult): CreditPolicyContext {
        val rate = product.baseRate.add(score.grade.ratePremium)
        val monthlyRevenue = i.revenueForLoad.divide(BigDecimal(12), MC)
        val existing = i.existingMonthlyPayments
        val metrics = mutableMapOf<String, Any?>(
            "score" to score.score,
            "grade" to score.grade.name,
            "pd" to score.grade.pd,
            "qualityCategory590P" to score.grade.qualityCategory,
            "rate" to rate,
            "verifiedRevenue" to i.verifiedRevenue,
            "verifiedRevenueSource" to i.verifiedRevenueSource,
            "documentRevenue" to i.documentRevenue?.let {
                mapOf("reported" to it.reported, "annual" to it.amount, "year" to it.year, "activeDays" to it.activeDays, "source" to it.source)
            },
            "revenueForLoad" to i.revenueForLoad,
            "existingMonthlyPayments" to existing,
            "maxDebtLoad" to MAX_DEBT_LOAD,
        )

        return CreditPolicyContext(i, product, score, rate, monthlyRevenue, existing, metrics)
    }
}
internal object CreditPrechecks {
    fun read(c: CreditPolicyContext): PolicyDecision? {
        val i = c.input
        val product = c.product
        val score = c.score
        val metrics = c.metrics
        // 1. Стоп-факторы
        val stops = CreditStopReasons.read(i, score)
        if (stops.isNotEmpty()) {
            return PolicyDecision(Outcome.REJECTED, stops,
                "К сожалению, сейчас банк не может выдать кредит. Причины отказа указаны ниже.",
                null, null, null, metrics)
        }

        // 2. Недоступен обязательный источник — решение без кредитной истории не принимаем автоматически
        if (!i.bkiAvailable) {
            return PolicyDecision(Outcome.MANUAL_REVIEW,
                listOf(Reason("SOURCE_UNAVAILABLE", "Бюро кредитных историй не ответило после повторных запросов",
                    "Не удалось получить сведения из бюро кредитных историй — заявку рассмотрит специалист")),
                "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.",
                null, null, null, metrics)
        }

        // 3. Документы: нужны, если продукт их требует и выручку нечем подтвердить
        val documents = product.documentsNeeded(i.amount)
        if (documents.isNotEmpty() && i.verifiedRevenue == null && !i.documentsProvided) {
            return PolicyDecision(Outcome.INFO_REQUESTED,
                listOf(Reason("DOCUMENTS_REQUIRED", "Нет подтверждения выручки: ни ГИР БО, ни оборотов по счёту",
                    "Чтобы подтвердить выручку, нужны документы")),
                "Банку нужно подтверждение выручки — ответьте на запрос ниже.",
                null,
                InfoRequestDraft("DOCUMENTS_REQUIRED",
                    "Подтвердите, пожалуйста, выручку бизнеса за последний год: загрузите документы или опишите, где можно их получить.",
                    documents),
                null, metrics)
        }

        return null
    }
}
internal object AffordableReasons {
    fun read(load: BigDecimal, score: ScoreResult): List<Reason> {
        return listOf(Reason("AFFORDABLE", "Нагрузка с новым платежом ${pct(load)} выручки при пороге ${pct(MAX_DEBT_LOAD)}",
                    "Платёж по кредиту комфортен для бизнеса: вместе с текущими кредитами — ${pct(load)} выручки")) + CreditStrengthReasons.read(score)
    }
}
internal object RequestedOfferDecision {
    fun read(c: CreditPolicyContext, capacity: RequestedCapacity): PolicyDecision {
        val i = c.input
        val product = c.product
        val score = c.score
        val rate = c.rate
        val metrics = c.metrics
        val requestedPayment = capacity.payment
        val load = capacity.load
        return PolicyDecision(Outcome.APPROVED,
                AffordableReasons.read(load, score),
                "Кредит одобрен на запрошенных условиях.",
                OfferTerms(product.code, i.amount, i.termMonths, rate, requestedPayment), null, null, metrics)
    }
}
internal object RequestedCapacityCalculator {
    fun read(c: CreditPolicyContext): RequestedCapacity {
        val payment = LoanMath.annuityPayment(c.input.amount, c.rate, c.input.termMonths)
        val load = if (c.monthlyRevenue.signum() <= 0) BigDecimal.ONE
            else c.existing.add(payment).divide(c.monthlyRevenue, 4, RoundingMode.HALF_UP)
        c.metrics["requestedPayment"] = payment
        c.metrics["debtLoad"] = load
        return RequestedCapacity(payment, load)
    }
}
internal object CounterCapacityCalculator {
    fun read(c: CreditPolicyContext, load: BigDecimal): CounterCapacity {
        val monthlyRevenue = c.monthlyRevenue
        val existing = c.existing
        val metrics = c.metrics
        val maxPayment = MAX_DEBT_LOAD.multiply(monthlyRevenue, MC).subtract(existing)
        metrics["maxAffordablePayment"] = maxPayment.setScale(0, RoundingMode.DOWN)
        val tooHigh = Reason("DEBT_LOAD", "Нагрузка с новым платежом ${pct(load)} выручки при пороге ${pct(MAX_DEBT_LOAD)}",
            "С учётом текущих платежей по кредитам (${rub(existing)} в месяц) платёж по запрошенной сумме превысил бы четверть выручки")
        return CounterCapacity(maxPayment, tooHigh)
    }
}
internal object CounterOfferOptions {
    fun read(c: CreditPolicyContext, capacity: CounterCapacity): OfferTerms? {
        val i = c.input
        val product = c.product
        val rate = c.rate
        val maxPayment = capacity.maxPayment
        // Тот же продукт: полная сумма на больший срок или меньшая сумма — выбираем вариант с большей суммой
        val options = buildList {
            if (product.maxTermMonths > i.termMonths) {
                val longPayment = LoanMath.annuityPayment(i.amount, rate, product.maxTermMonths)
                if (longPayment <= maxPayment) add(OfferTerms(product.code, i.amount, product.maxTermMonths, rate, longPayment))
            }
            listOf(i.termMonths, product.maxTermMonths).distinct().forEach { term ->
                val amount = LoanMath.maxAmountForPayment(maxPayment, rate, term).divide(STEP, 0, RoundingMode.DOWN).multiply(STEP)
                    .min(i.amount)
                if (amount >= product.minAmount) add(OfferTerms(product.code, amount, term, rate, LoanMath.annuityPayment(amount, rate, term)))
            }
        }
        return options.maxWithOrNull(compareBy<OfferTerms> { it.amount }.thenBy { -it.termMonths })
    }
}
internal object NoCapacityDecision {
    fun read(c: CreditPolicyContext, capacity: CounterCapacity): PolicyDecision {
        val tooHigh = capacity.reason
        val metrics = c.metrics
        return PolicyDecision(Outcome.REJECTED,
                listOf(tooHigh, Reason("NO_CAPACITY", "Текущие платежи уже превышают ${pct(MAX_DEBT_LOAD)} выручки",
                    "Текущие платежи по кредитам уже занимают больше четверти выручки — новый кредит сейчас будет слишком тяжёлым")),
                "Сейчас банк не может выдать кредит: нагрузка по действующим кредитам уже высокая.", null, null, null, metrics)
    }
}
internal object BelowMinimumDecision {
    fun read(c: CreditPolicyContext, capacity: CounterCapacity): PolicyDecision {
        val tooHigh = capacity.reason
        val metrics = c.metrics
        val product = c.product
        return PolicyDecision(Outcome.REJECTED,
                listOf(tooHigh, Reason("BELOW_MIN", "Доступная сумма меньше минимальной по продукту",
                    "Доступная сумма меньше минимальной по продукту ${rub(product.minAmount)}")),
                "Сейчас банк не может выдать кредит на этих условиях.", null, null, null, metrics)
    }
}
internal object CounterApprovedDecision {
    fun read(c: CreditPolicyContext, capacity: CounterCapacity, best: OfferTerms): PolicyDecision {
        val i = c.input
        val metrics = c.metrics
        val tooHigh = capacity.reason
        val changes = buildList {
            if (best.amount < i.amount) add("сумма ${rub(best.amount)} вместо ${rub(i.amount)}")
            if (best.termMonths != i.termMonths) add("срок ${best.termMonths} мес. вместо ${i.termMonths}")
        }.joinToString(", ")
        return PolicyDecision(Outcome.COUNTER_OFFER,
            listOf(tooHigh, Reason("COUNTER_TERMS", "Контрпредложение: $changes",
                "Банк готов выдать кредит на других условиях: $changes — так платёж уложится в комфортную нагрузку")),
            "Банк готов выдать кредит на других условиях — сравните и решите.",
            best, null, null, metrics)
    }
}
internal object CounterOfferPolicy {
    fun read(c: CreditPolicyContext, load: BigDecimal): PolicyDecision {
        val capacity = CounterCapacityCalculator.read(c, load)
        if (capacity.maxPayment <= BigDecimal.ZERO) return NoCapacityDecision.read(c, capacity)
        val best = CounterOfferOptions.read(c, capacity) ?: return BelowMinimumDecision.read(c, capacity)
        return CounterApprovedDecision.read(c, capacity, best)
    }
}
internal object CreditAffordability {
    fun read(c: CreditPolicyContext): PolicyDecision {
        val capacity = RequestedCapacityCalculator.read(c)
        return if (capacity.load <= MAX_DEBT_LOAD) RequestedOfferDecision.read(c, capacity)
        else CounterOfferPolicy.read(c, capacity.load)
    }
}
internal object ManualReviewDecision {
    fun apply(candidate: PolicyDecision, triggers: List<Reason>): PolicyDecision {
            return candidate.copy(
                outcome = Outcome.MANUAL_REVIEW,
                reasons = triggers + candidate.reasons,
                clientMessage = "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.",
                recommendation = candidate.outcome,
            )
    }
}
internal object CreditPolicyRules {
    fun decide(c: CreditPolicyContext): PolicyDecision {
        CreditPrechecks.read(c)?.let { return it }
        val candidate = CreditAffordability.read(c)
        if (candidate.outcome == Outcome.REJECTED) return candidate
        val triggers = CreditManualReasons.read(c.input, c.product, c.score)
        return if (triggers.isEmpty()) candidate else ManualReviewDecision.apply(candidate, triggers)
    }
}
