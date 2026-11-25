package ru.smartcredit.api.assessment

import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import ru.smartcredit.fns.EntityStatus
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

/**
 * Кредитная политика v1: правила хранятся в коде, версия фиксируется в каждом решении.
 * Порядок: стоп-факторы → недоступный обязательный источник → документы → доступность платежа
 * (с поиском контрпредложения) → основания для ручного рассмотрения.
 * Ставка = базовая ставка продукта + надбавка за грейд, поэтому одна оценка риска даёт разные условия
 * на разных продуктах.
 */
object CreditPolicy {
    const val VERSION = "policy-v1"
    val MAX_DEBT_LOAD = BigDecimal("0.25")
    private val MC = MathContext.DECIMAL64
    private val STEP = BigDecimal(10_000)

    fun decide(i: AssessmentInput, product: Product, score: ScoreResult): PolicyDecision {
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

        // 1. Стоп-факторы
        val stops = stopReasons(i, score)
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

        // 4. Доступность платежа и поиск контрпредложения
        val requestedPayment = LoanMath.annuityPayment(i.amount, rate, i.termMonths)
        val load = load(existing, requestedPayment, monthlyRevenue)
        metrics["requestedPayment"] = requestedPayment
        metrics["debtLoad"] = load
        val candidate: PolicyDecision = if (load <= MAX_DEBT_LOAD) {
            PolicyDecision(Outcome.APPROVED,
                listOf(Reason("AFFORDABLE", "Нагрузка с новым платежом ${pct(load)} выручки при пороге ${pct(MAX_DEBT_LOAD)}",
                    "Платёж по кредиту комфортен для бизнеса: вместе с текущими кредитами — ${pct(load)} выручки")) + strengths(score),
                "Кредит одобрен на запрошенных условиях.",
                OfferTerms(product.code, i.amount, i.termMonths, rate, requestedPayment), null, null, metrics)
        } else {
            counterOffer(i, product, rate, monthlyRevenue, existing, load, metrics)
        }
        if (candidate.outcome == Outcome.REJECTED) return candidate

        // 5. Основания для ручного рассмотрения: система рекомендует, решает специалист
        val triggers = manualReviewReasons(i, product, score)
        if (triggers.isNotEmpty()) {
            return candidate.copy(
                outcome = Outcome.MANUAL_REVIEW,
                reasons = triggers + candidate.reasons,
                clientMessage = "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.",
                recommendation = candidate.outcome,
            )
        }
        return candidate
    }

    private fun stopReasons(i: AssessmentInput, score: ScoreResult): List<Reason> = buildList {
            if (i.companyStatus != null && i.companyStatus != EntityStatus.ACTIVE) {
                add(Reason("COMPANY_NOT_ACTIVE", "Компания не действует по данным реестра",
                    "По данным реестра компания ликвидируется или прекратила деятельность"))
            }
            i.bki?.summary?.let { s ->
                if (s.currentOverdue > BigDecimal.ZERO) {
                    add(Reason("CURRENT_OVERDUE", "Текущая просроченная задолженность ${rub(s.currentOverdue)}",
                        "Есть непогашенная просрочка по действующему кредиту — ${rub(s.currentOverdue)}"))
                }
                if (s.worstOverdueDays24m >= 90) {
                    add(Reason("OVERDUE_90", "Просрочка ${s.worstOverdueDays24m} дней за последние 24 месяца",
                        "За последние два года была просрочка больше 90 дней"))
                }
            }
            if (score.grade == Grade.E) {
                add(Reason("LOW_SCORE", "Грейд E (балл ${score.score})", "Оценка риска по заявке сейчас слишком высокая"))
            }
        }

    private fun manualReviewReasons(i: AssessmentInput, product: Product, score: ScoreResult): List<Reason> = buildList {
            if (i.amount > product.autoDecisionLimit) {
                add(Reason("ABOVE_AUTO_LIMIT", "Сумма ${rub(i.amount)} больше лимита автоматического решения ${rub(product.autoDecisionLimit)}",
                    "Сумма больше лимита автоматического решения — условия подтвердит специалист"))
            }
            if (score.grade == Grade.D) {
                add(Reason("GRADE_D", "Грейд D (балл ${score.score}) — нужна экспертиза", "Заявке нужна экспертная оценка специалиста"))
            }
            i.taxpayer?.let { t ->
                if (t.unreliableInfo || t.massAddress || t.massHead) {
                    add(Reason("FNS_FLAGS", "Признаки риска по данным ФНС", "Специалисту нужно уточнить сведения из реестра"))
                }
            }
            i.revenueDiscrepancy?.takeIf { it > BigDecimal("0.5") }?.let {
                add(Reason("REVENUE_DISCREPANCY", "Заявленная выручка расходится с подтверждённой на ${pct(it)}",
                    "Специалисту нужно сверить выручку"))
            }
            // Клиент ответил на запрос документов, но выручку подтвердить нечем: ответ проверяет человек
            if (i.documentsProvided && i.verifiedRevenue == null) {
                add(Reason("REVENUE_NOT_CONFIRMED", "Ответ на запрос документов не подтверждает выручку: документ не приложен или не распознан",
                    "Специалист проверит ваш ответ на запрос документов"))
            }
            if (i.documentInnMismatch) {
                add(Reason("DOCUMENT_INN_MISMATCH", "Среди документов есть выписанный на другой ИНН",
                    "Специалисту нужно проверить приложенные документы"))
            }
        }

    private fun counterOffer(
        i: AssessmentInput, product: Product, rate: BigDecimal, monthlyRevenue: BigDecimal,
        existing: BigDecimal, load: BigDecimal, metrics: MutableMap<String, Any?>,
    ): PolicyDecision {
        val maxPayment = MAX_DEBT_LOAD.multiply(monthlyRevenue, MC).subtract(existing)
        metrics["maxAffordablePayment"] = maxPayment.setScale(0, RoundingMode.DOWN)
        val tooHigh = Reason("DEBT_LOAD", "Нагрузка с новым платежом ${pct(load)} выручки при пороге ${pct(MAX_DEBT_LOAD)}",
            "С учётом текущих платежей по кредитам (${rub(existing)} в месяц) платёж по запрошенной сумме превысил бы четверть выручки")
        if (maxPayment <= BigDecimal.ZERO) {
            return PolicyDecision(Outcome.REJECTED,
                listOf(tooHigh, Reason("NO_CAPACITY", "Текущие платежи уже превышают ${pct(MAX_DEBT_LOAD)} выручки",
                    "Текущие платежи по кредитам уже занимают больше четверти выручки — новый кредит сейчас будет слишком тяжёлым")),
                "Сейчас банк не может выдать кредит: нагрузка по действующим кредитам уже высокая.", null, null, null, metrics)
        }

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
        val best = options.maxWithOrNull(compareBy<OfferTerms> { it.amount }.thenBy { -it.termMonths })
            ?: return PolicyDecision(Outcome.REJECTED,
                listOf(tooHigh, Reason("BELOW_MIN", "Доступная сумма меньше минимальной по продукту",
                    "Доступная сумма меньше минимальной по продукту ${rub(product.minAmount)}")),
                "Сейчас банк не может выдать кредит на этих условиях.", null, null, null, metrics)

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

    private fun strengths(score: ScoreResult): List<Reason> =
        score.factors.filter { it.points >= 30 }.take(2).map { Reason("STRENGTH_${it.code}", it.explanation, it.explanation) }

    private fun load(existing: BigDecimal, payment: BigDecimal, monthlyRevenue: BigDecimal): BigDecimal =
        if (monthlyRevenue.signum() <= 0) BigDecimal.ONE
        else existing.add(payment).divide(monthlyRevenue, 4, RoundingMode.HALF_UP)

    private fun pct(x: BigDecimal) = "${x.multiply(BigDecimal(100)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}%"

    fun rub(x: BigDecimal) = MoneyFormat.rub(x)
}
