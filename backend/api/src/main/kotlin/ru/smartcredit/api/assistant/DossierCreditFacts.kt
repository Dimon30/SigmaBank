package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier

import ru.smartcredit.api.backoffice.*
internal object DossierCreditFacts {
    fun read(d: DossierCredit): Map<String, Any?> = mapOf(
        "скоринг" to d.scoring?.let { s ->
            mapOf("балл" to s.score, "грейд" to s.grade, "факторы" to s.factors.map { "${it.title}: ${it.value} (${if (it.points > 0) "+" else ""}${it.points})" })
        },
        "решение системы" to d.assessment.decisions.lastOrNull()?.let { mapOf("исход" to it.outcome.name, "рекомендация" to it.recommendation?.name,
            "причины" to it.reasons.map { r -> Redact.text(r.title) }) },

    )
}
