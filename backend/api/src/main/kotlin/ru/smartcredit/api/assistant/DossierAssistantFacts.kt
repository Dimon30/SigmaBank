package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier

/** Набор фактов для саммари сотруднику отделён от клиентского объяснения. */
internal object DossierAssistantFacts {
    /** Факты досье для модели: без ФИО и реквизитов; тексты причин и сверки — через Redact (в них бывают ИНН). */
    fun read(d: Dossier): Map<String, Any?> = mapOf(
        "заявка" to mapOf("продукт" to d.application.productName, "сумма" to d.application.amount?.let(CreditPolicy::rub),
            "срок, мес." to d.application.termMonths, "цель" to d.application.purposeTitle, "статус" to d.application.statusTitle),
        "компания" to mapOf("тип" to d.company.kindTitle, "в бизнесе, мес." to d.company.businessAgeMonths,
            "вид деятельности" to d.company.mainActivity?.name),
        "скоринг" to d.scoring?.let { s ->
            mapOf("балл" to s.score, "грейд" to s.grade, "факторы" to s.factors.map { "${it.title}: ${it.value} (${if (it.points > 0) "+" else ""}${it.points})" })
        },
        "решение системы" to d.decisions.lastOrNull()?.let { mapOf("исход" to it.outcome.name, "рекомендация" to it.recommendation?.name,
            "причины" to it.reasons.map { r -> Redact.text(r.title) }) },
        "кредитная история" to d.creditReport?.let { b -> mapOf("обязательств" to b.summary.activeObligations,
            "платежи в месяц" to CreditPolicy.rub(b.summary.monthlyPayments), "текущая просрочка" to CreditPolicy.rub(b.summary.currentOverdue),
            "худшая просрочка за 24 мес., дн." to b.summary.worstOverdueDays24m, "запросов за 30 дн." to b.inquiries30d) },
        "источники" to d.sources.map { "${it.title}: ${it.statusTitle}" },
        "документы" to d.documents.map { doc -> mapOf("вид" to doc.kindTitle, "год" to doc.year, "статус" to doc.statusTitle,
            "сверка" to doc.checks.filter { it.ok == false }.map { Redact.text(it.text) }) },
    )

}
