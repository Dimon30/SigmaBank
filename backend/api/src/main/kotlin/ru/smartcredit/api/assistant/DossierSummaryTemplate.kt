package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier
import java.time.OffsetDateTime

/** Саммари сотруднику: факты, риски, сильные стороны и вопросы в стабильном порядке. */
internal object DossierSummaryTemplate {
    fun render(d: Dossier): DossierSummary = DossierSummary(
        DossierOverviewTemplate.render(d), DossierRisksTemplate.render(d), DossierStrengthsTemplate.render(d), DossierQuestionsTemplate.render(d), AnswerSource.TEMPLATE, null, OffsetDateTime.now(),
    )

}
