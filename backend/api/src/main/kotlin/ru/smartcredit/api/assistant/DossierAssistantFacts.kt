package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier

import ru.smartcredit.api.backoffice.*
internal object DossierAssistantFacts {
    fun read(d: Dossier): Map<String, Any?> {
        val context = DossierContextFacts.read(d.context)
        val credit = DossierCreditFacts.read(d.credit)
        val sources = DossierSourceFacts.read(d.sourcesSection)
        return linkedMapOf("заявка" to context["заявка"], "компания" to context["компания"],
            "скоринг" to credit["скоринг"], "решение системы" to credit["решение системы"],
            "кредитная история" to sources["кредитная история"], "источники" to sources["источники"], "документы" to context["документы"])
    }
}
