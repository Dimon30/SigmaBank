package ru.smartcredit.api.assessment

/** Сильные стороны по уже рассчитанным факторам. */
internal object CreditStrengthReasons {
    fun read(score: ScoreResult): List<Reason> =
        score.factors.filter { it.points >= 30 }.take(2).map { Reason("STRENGTH_${it.code}", it.explanation, it.explanation) }
}
