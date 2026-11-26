package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier

import ru.smartcredit.api.backoffice.*
internal object DossierContextFacts {
    fun read(d: DossierContext): Map<String, Any?> = mapOf(
        "заявка" to mapOf("продукт" to d.application.details.productName, "сумма" to d.application.details.amount?.let(ru.smartcredit.api.common.MoneyFormat::rub),
            "срок, мес." to d.application.details.termMonths, "цель" to d.application.details.purposeTitle, "статус" to d.application.details.statusTitle),
        "компания" to mapOf("тип" to d.company.kindTitle, "в бизнесе, мес." to d.company.businessAgeMonths,
            "вид деятельности" to d.company.mainActivity?.name),
        "документы" to d.documents.map { doc -> mapOf("вид" to doc.kindTitle, "год" to doc.year, "статус" to doc.statusTitle,
            "сверка" to doc.checks.filter { it.ok == false }.map { Redact.text(it.text) }) },
    )
}
