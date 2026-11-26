package ru.smartcredit.api.assistant

import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.backoffice.Dossier
import java.time.OffsetDateTime

internal object DossierQuestionsTemplate {
    fun render(d: Dossier): List<String> {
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


}
