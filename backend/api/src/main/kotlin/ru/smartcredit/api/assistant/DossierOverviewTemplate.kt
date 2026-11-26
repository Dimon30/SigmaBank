package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier
import java.time.OffsetDateTime

internal object DossierOverviewTemplate {
    fun render(d: Dossier): String {
        val a = d.application
        val s = d.scoring
        val last = d.decisions.lastOrNull()
        return buildString {
            append("${d.company.kindTitle}, ${d.company.mainActivity?.name?.replaceFirstChar(Char::lowercase) ?: "вид деятельности не указан"}")
            d.company.businessAgeMonths?.let { append(", в бизнесе ${it / 12} г. ${it % 12} мес") }
            append(". Запрошено ${a.amount?.let(ru.smartcredit.api.common.MoneyFormat::rub) ?: "—"} на ${a.termMonths ?: "—"} мес. (${a.productName ?: "продукт не выбран"}).")
            if (s != null) append(" Скоринг: ${s.score} баллов, грейд ${s.grade}.")
            last?.recommendation?.let { append(" Система рекомендует: ${OUTCOMES[it.name] ?: it.name}.") }
        }
    }

    private val REVIEW_CODES = setOf("ABOVE_AUTO_LIMIT", "GRADE_D", "FNS_FLAGS", "REVENUE_DISCREPANCY", "REVENUE_NOT_CONFIRMED",
        "DOCUMENT_INN_MISMATCH", "SOURCE_UNAVAILABLE", "TECHNICAL", "DEBT_LOAD", "CURRENT_OVERDUE", "OVERDUE_90", "LOW_SCORE")
    private val OUTCOMES = mapOf("APPROVED" to "одобрить", "COUNTER_OFFER" to "одобрить на других условиях", "REJECTED" to "отказать")
}
