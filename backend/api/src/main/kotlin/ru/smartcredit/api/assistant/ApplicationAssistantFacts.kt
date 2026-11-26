package ru.smartcredit.api.assistant

import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.assessment.CreditPolicy

/** Факты для объяснения клиенту: публичные сведения заявки и редактирование свободного текста. */
internal object ApplicationAssistantFacts {
    /** Только то, что клиент и так видит в кабинете, без внутренних метрик банка; свободный текст — через Redact. */
    fun read(app: ApplicationView): Map<String, Any?> = mapOf(
        "статус" to app.stage.title,
        "описание статуса" to app.stage.description,
        "следующий шаг" to app.stage.nextStep,
        "продукт" to app.product?.name,
        "запрошено" to app.amount?.let(ru.smartcredit.api.common.MoneyFormat::rub),
        "срок, мес." to app.termMonths,
        "решение" to app.decision?.let { mapOf("итог" to Redact.text(it.message), "причины" to it.reasons.map(Redact::text)) },
        "предложение банка" to app.offer?.let {
            mapOf("сумма" to ru.smartcredit.api.common.MoneyFormat.rub(it.amount), "срок, мес." to it.termMonths, "ставка, %" to it.rate,
                "платёж в месяц" to ru.smartcredit.api.common.MoneyFormat.rub(it.monthlyPayment), "отличия от заявки" to it.changes)
        },
        "запрос банка" to app.infoRequest?.takeIf { it.state == "OPEN" }?.let {
            mapOf("вопрос" to Redact.text(it.question), "документы" to it.requiredDocuments.map(Redact::text))
        },
    )

}
