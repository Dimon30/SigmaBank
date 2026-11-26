package ru.smartcredit.api.assistant

import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.assessment.CreditPolicy

/** Объяснение для клиента при недоступности модели, по данным его кабинета. */
internal object ApplicationExplanationTemplate {
    fun render(app: ApplicationView): String = buildString {
        append(app.stage.description.trimEnd('.')).append(". ")
        app.decision?.let { d ->
            if (d.reasons.isNotEmpty()) append("Главное: ").append(d.reasons.take(2).joinToString("; ") { it.trimEnd('.') }).append(". ")
        }
        app.offer?.takeIf { it.state == "ACTIVE" }?.let {
            append("Банк предлагает ${ru.smartcredit.api.common.MoneyFormat.rub(it.amount)} на ${it.termMonths} мес. под ${it.rate}% — платёж ${ru.smartcredit.api.common.MoneyFormat.rub(it.monthlyPayment)} в месяц. ")
        }
        app.stage.nextStep?.let { append("Что дальше: ").append(it.trimEnd('.')).append('.') }
    }.trim()

}
