package ru.smartcredit.api.assessment

import ru.smartcredit.api.assessment.CreditDecisionText.percent as pct
import ru.smartcredit.api.common.MoneyFormat.rub
import ru.smartcredit.api.product.Product
import ru.smartcredit.fns.EntityStatus
import java.math.BigDecimal

/** Причины остановки и ручного рассмотрения, в прежнем порядке приоритетов. */
internal object CreditDecisionReasons {
    fun stops(i: AssessmentInput, score: ScoreResult): List<Reason> = buildList {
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

    fun manualReview(i: AssessmentInput, product: Product, score: ScoreResult): List<Reason> = buildList {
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

    fun strengths(score: ScoreResult): List<Reason> =
        score.factors.filter { it.points >= 30 }.take(2).map { Reason("STRENGTH_${it.code}", it.explanation, it.explanation) }

}
