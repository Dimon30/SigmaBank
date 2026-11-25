package ru.smartcredit.api.assessment

import java.math.BigDecimal
import java.math.RoundingMode

internal object ScorecardFactor {
    fun create(code: String, title: String, value: String, points: Int, explanation: String) =
        Factor(code, title, value, points, if (points > 0) Impact.POSITIVE else if (points < 0) Impact.NEGATIVE else Impact.NEUTRAL, explanation)

    fun percent(x: BigDecimal) = "${x.multiply(BigDecimal(100)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}%"

}
