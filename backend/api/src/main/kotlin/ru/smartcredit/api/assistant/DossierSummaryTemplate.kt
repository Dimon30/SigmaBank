package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier
import java.time.OffsetDateTime

/** Саммари сотруднику: факты, риски, сильные стороны и вопросы в стабильном порядке. */
internal object DossierSummaryTemplate {
    fun render(d: Dossier): DossierSummary = DossierSummary(
        overview(d), risks(d), strengths(d), questions(d), AnswerSource.TEMPLATE, null, OffsetDateTime.now(),
    )

    private fun overview(d: Dossier): String {
        val a = d.application
        val s = d.scoring
        val last = d.decisions.lastOrNull()
        return buildString {
            append("${d.company.kindTitle}, ${d.company.mainActivity?.name?.replaceFirstChar(Char::lowercase) ?: "вид деятельности не указан"}")
            d.company.businessAgeMonths?.let { append(", в бизнесе ${it / 12} г. ${it % 12} мес") }
            append(". Запрошено ${a.amount?.let(CreditPolicy::rub) ?: "—"} на ${a.termMonths ?: "—"} мес. (${a.productName ?: "продукт не выбран"}).")
            if (s != null) append(" Скоринг: ${s.score} баллов, грейд ${s.grade}.")
            last?.recommendation?.let { append(" Система рекомендует: ${OUTCOMES[it.name] ?: it.name}.") }
        }
    }

    private fun risks(d: Dossier): List<String> {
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

    private fun strengths(d: Dossier): List<String> {
        val s = d.scoring
        return s?.factors?.filter { it.points > 0 }?.sortedByDescending { it.points }?.take(3)
            ?.map { "${it.title}: ${it.value}" }.orEmpty()
    }

    private fun questions(d: Dossier): List<String> {
        val a = d.application
        val last = d.decisions.lastOrNull()
        return buildList {
            val codes = last?.reasons?.map { it.code }.orEmpty()
            if ("SOURCE_UNAVAILABLE" in codes) add("Попросить справки банков об отсутствии просрочек по действующим кредитам")
            if ("REVENUE_DISCREPANCY" in codes || "REVENUE_NOT_CONFIRMED" in codes) add("Уточнить выручку за последний год и попросить подтверждающие документы")
            if ("ABOVE_AUTO_LIMIT" in codes && a.form.path("collateral").path("type").isString) add("Запросить документы на залог и подтвердить его стоимость")
            if ("FNS_FLAGS" in codes) add("Уточнить адрес и состав руководства — по данным ФНС есть признаки риска")
            if (isEmpty()) add("Подтвердить цель кредита и график поступлений на ближайшие месяцы")
        }.take(3)
    }


    private val REVIEW_CODES = setOf("ABOVE_AUTO_LIMIT", "GRADE_D", "FNS_FLAGS", "REVENUE_DISCREPANCY", "REVENUE_NOT_CONFIRMED",
        "DOCUMENT_INN_MISMATCH", "SOURCE_UNAVAILABLE", "TECHNICAL", "DEBT_LOAD", "CURRENT_OVERDUE", "OVERDUE_90", "LOW_SCORE")
    private val OUTCOMES = mapOf("APPROVED" to "одобрить", "COUNTER_OFFER" to "одобрить на других условиях", "REJECTED" to "отказать")
}
