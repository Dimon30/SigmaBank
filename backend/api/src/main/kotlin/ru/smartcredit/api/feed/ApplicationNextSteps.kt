package ru.smartcredit.api.feed

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ClientTimeline
import ru.smartcredit.api.assessment.CreditPolicy
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime

internal object ApplicationNextSteps {
    fun nextSteps(apps: List<Application>): List<FeedCard> = apps.mapNotNull { a ->
        val (title, body) = when (a.status) {
            ApplicationStatus.INFO_REQUESTED -> "Банк ждёт ваш ответ по заявке ${a.number}" to "Ответьте на вопрос — заявка продолжит рассмотрение автоматически."
            ApplicationStatus.APPROVED -> "Кредит одобрен — заявка ${a.number}" to "Посмотрите условия и примите предложение."
            ApplicationStatus.COUNTER_OFFER -> "Банк предлагает другие условия — заявка ${a.number}" to "Сравните условия с запросом и примите решение."
            ApplicationStatus.OFFER_ACCEPTED -> "Подпишите договор по заявке ${a.number}" to "Подписание — паролем от кабинета, без SMS и визита в банк."
            ApplicationStatus.DRAFT -> "Черновик ${a.number} ждёт отправки" to "Данные сохранены — осталось заполнить заявку и отправить её."
            else -> return@mapNotNull null
        }
        FeedCard("step:${a.id}:${a.status}", FeedKind.NEXT_STEP, title, body, "/applications/${a.id}", "Открыть заявку",
            a.updatedAt, pinned = true, read = false, why = listOf("Нужно ваше действие по заявке"))
    }

}
