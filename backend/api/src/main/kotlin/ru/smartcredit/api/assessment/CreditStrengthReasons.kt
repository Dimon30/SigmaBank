package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import ru.smartcredit.api.common.MoneyFormat.rub
import ru.smartcredit.api.product.Product
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal

/** Сильные стороны по уже рассчитанным факторам. */
internal object CreditStrengthReasons {
    fun read(score: ScoreResult): List<Reason> =
        score.factors.filter { it.points >= 30 }.take(2).map { Reason("STRENGTH_${it.code}", it.explanation, it.explanation) }
}
