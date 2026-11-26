package ru.smartcredit.api.backoffice.query

import ru.smartcredit.api.backoffice.FunnelStep
import java.math.BigDecimal
import java.math.RoundingMode

internal object FunnelShares {
    fun apply(steps: List<FunnelStep>): List<FunnelStep> {
        val first = steps.firstOrNull()?.count ?: 0
        return steps.map { it.copy(share = if (first == 0) null else BigDecimal(it.count).divide(BigDecimal(first), 6, RoundingMode.HALF_UP)) }
    }
}
