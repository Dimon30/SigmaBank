package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier

import ru.smartcredit.api.backoffice.*
internal object DossierSourceFacts {
    fun read(d: DossierSources): Map<String, Any?> = mapOf(
        "кредитная история" to d.creditReport?.let { b -> mapOf("обязательств" to b.summary.activeObligations,
            "платежи в месяц" to ru.smartcredit.api.common.MoneyFormat.rub(b.summary.monthlyPayments), "текущая просрочка" to ru.smartcredit.api.common.MoneyFormat.rub(b.summary.currentOverdue),
            "худшая просрочка за 24 мес., дн." to b.summary.worstOverdueDays24m, "запросов за 30 дн." to b.inquiries30d) },
        "источники" to d.states.map { "${it.title}: ${it.statusTitle}" },

    )
}
