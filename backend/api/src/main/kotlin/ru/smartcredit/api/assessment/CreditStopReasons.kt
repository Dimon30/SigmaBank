package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import ru.smartcredit.api.common.MoneyFormat.rub
import ru.smartcredit.api.product.Product
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal

/** Стоп-факторы кредитного решения. */
internal object CreditStopReasons {
    fun read(i: AssessmentInput, score: ScoreResult): List<Reason> = buildList {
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
}
