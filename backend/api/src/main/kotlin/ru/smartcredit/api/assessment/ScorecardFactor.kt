package ru.smartcredit.api.assessment


internal object ScorecardFactor {
    fun create(code: String, title: String, value: String, points: Int, explanation: String) =
        Factor(code, title, value, points, if (points > 0) Impact.POSITIVE else if (points < 0) Impact.NEGATIVE else Impact.NEUTRAL, explanation)
}
