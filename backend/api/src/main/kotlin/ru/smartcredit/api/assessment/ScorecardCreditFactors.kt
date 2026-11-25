package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.ScorecardFactor.create as f
import ru.smartcredit.api.assessment.ScorecardFactor.percent as pct
import java.math.BigDecimal
import java.math.RoundingMode

/** Независимые правила группы факторов; значения и порядок факторов задаёт Scorecard. */
internal object ScorecardCreditFactors {
    fun creditHistory(i: AssessmentInput): Factor {
        val bki = i.bki ?: return f("CREDIT_HISTORY", "Кредитная история", "нет данных", 0,
            if (i.bkiAvailable) "Кредитная история не найдена" else "Бюро кредитных историй не ответило")
        if (bki.obligations.isEmpty()) return f("CREDIT_HISTORY", "Кредитная история", "нет кредитов", -10, "Кредитов раньше не было — истории для оценки нет")
        val worst = bki.summary.worstOverdueDays24m
        return when {
            worst == 0 -> f("CREDIT_HISTORY", "Кредитная история", "без просрочек", 40, "Все платежи за 2 года — вовремя")
            worst < 30 -> f("CREDIT_HISTORY", "Кредитная история", "просрочка до 30 дней", -20, "Были небольшие просрочки за 2 года")
            worst < 90 -> f("CREDIT_HISTORY", "Кредитная история", "просрочка 30–89 дней", -80, "Были значительные просрочки за 2 года")
            else -> f("CREDIT_HISTORY", "Кредитная история", "просрочка 90+ дней", -150, "Просрочка больше 90 дней за 2 года")
        }
    }


    fun inquiries(i: AssessmentInput): Factor {
        val bki = i.bki ?: return f("INQUIRIES", "Обращения за кредитами", "нет данных", 0, "Нет данных бюро")
        val n = bki.inquiries30d
        val points = when {
            n >= 4 -> -30
            n >= 2 -> -10
            else -> 0
        } - (if (bki.rejections180d >= 2) 20 else 0)
        val note = if (points < 0) "Частые обращения за кредитами в последнее время" else "Обращений за кредитами немного"
        return f("INQUIRIES", "Обращения за кредитами", "$n за 30 дней, отказов за 180 дней: ${bki.rejections180d}", points, note)
    }


}
