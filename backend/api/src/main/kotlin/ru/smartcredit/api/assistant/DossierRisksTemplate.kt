package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier
import java.time.OffsetDateTime

internal object DossierRisksTemplate {
    fun render(d: Dossier): List<String> {
        val s = d.scoring
        val last = d.decisions.lastOrNull()
        return buildList {
            last?.reasons?.filter { it.code in REVIEW_CODES }?.forEach { add(it.title) }
            s?.factors?.filter { it.points < 0 }?.sortedBy { it.points }?.forEach { add("${it.title}: ${it.value} (${it.points})") }
            if (last?.reasons?.none { it.code == "SOURCE_UNAVAILABLE" } != false) {
                d.sources.filter { it.status == "UNAVAILABLE" }.forEach { add("Не ответил источник: ${it.title}") }
            }
            d.documents.flatMap { doc -> doc.checks.filter { it.ok == false }.map { "${doc.fileName}: ${it.text}" } }.forEach { add(it) }
        }.distinct().take(4)
    }

    private val REVIEW_CODES = setOf("ABOVE_AUTO_LIMIT", "GRADE_D", "FNS_FLAGS", "REVENUE_DISCREPANCY", "REVENUE_NOT_CONFIRMED",
        "DOCUMENT_INN_MISMATCH", "SOURCE_UNAVAILABLE", "TECHNICAL", "DEBT_LOAD", "CURRENT_OVERDUE", "OVERDUE_90", "LOW_SCORE")
    private val OUTCOMES = mapOf("APPROVED" to "одобрить", "COUNTER_OFFER" to "одобрить на других условиях", "REJECTED" to "отказать")
}
