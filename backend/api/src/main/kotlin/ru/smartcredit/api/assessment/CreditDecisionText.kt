package ru.smartcredit.api.assessment

import java.math.BigDecimal
import java.math.RoundingMode

/** Единое отображение доли в причинах решения и условиях контрпредложения. */
internal object CreditDecisionText {
    fun percent(x: BigDecimal) = "${x.multiply(BigDecimal(100)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}%"
}
