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

/** Шаги конвейера, которые не попадают в ленту. */
private val PIPELINE_STEPS = setOf(ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING)

/** Действия клиента, предложения по заявкам и последние значимые события. */
@Service
internal class ApplicationFeedCards(private val events: EventRepository) {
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

    // ---------------------------------------------------------------- персональные предложения

    fun offers(ctx: FeedContext, apps: List<Application>): List<FeedCard> = buildList {
        val turnover = ctx.turnover
        if (ctx.bankClient == true && turnover != null) {
            val limit = turnover.multiply(BigDecimal("0.5")).min(BigDecimal(5_000_000))
                .divide(BigDecimal(50_000), 0, RoundingMode.DOWN).multiply(BigDecimal(50_000))
            if (limit >= BigDecimal(100_000)) {
                add(FeedCard("offer:overdraft", FeedKind.OFFER, "Предварительно одобрен овердрафт до ${CreditPolicy.rub(limit)}",
                    "Лимит на расчётном счёте на случай, если покупатели задерживают оплату. Проценты — только за использованные деньги.",
                    "/credit", "Подобрать кредит", OffsetDateTime.now().minusHours(6), pinned = false, read = false,
                    why = listOf("Вы клиент банка: средние поступления на счёт — ${CreditPolicy.rub(turnover)} в месяц")))
            }
        }
        apps.firstOrNull { it.status == ApplicationStatus.COUNTER_OFFER }?.let { a ->
            add(FeedCard("offer:collateral:${a.id}", FeedKind.OFFER, "Нужна полная сумма? Рассмотрите кредит с залогом",
                "С залогом нагрузка оценивается мягче, а ставка ниже. Подберите продукт под ту же задачу.",
                "/credit", "Подобрать продукт", a.updatedAt.minusMinutes(1), pinned = false, read = false,
                why = listOf("По вашей заявке ${a.number} банк предложил меньшую сумму")))
        }
    }

    // ---------------------------------------------------------------- новости по заявкам

    /** В ленту попадают вехи заявки; промежуточные шаги конвейера остаются в истории заявки. */
    private fun ApplicationEvent.isMilestone(): Boolean = when (type) {
        EventTypes.DRAFT_CREATED, EventTypes.SOURCES_COLLECTED, EventTypes.SOURCE_RETRY, EventTypes.SCORING_COMPLETED,
        EventTypes.DOCUMENT_UPLOADED, EventTypes.DOCUMENT_REMOVED -> false
        EventTypes.STATUS_CHANGED -> toStatus !in PIPELINE_STEPS
        else -> true
    }

    fun recentEvents(apps: List<Application>): List<FeedCard> {
        val numbers = apps.associate { it.id to it.number }
        return apps.flatMap { events.listByApplication(it.id) }
            .filter { it.isMilestone() }
            .mapNotNull { e -> ClientTimeline.clientTimelineItem(e)?.let { e to it } }
            .sortedByDescending { it.first.id }
            .take(5)
            .map { (e, item) ->
                FeedCard("event:${e.id}", FeedKind.EVENT, item.title, listOfNotNull("Заявка ${numbers[e.applicationId]}", item.description).joinToString(" · "),
                    "/applications/${e.applicationId}", "Открыть заявку", e.createdAt, pinned = false, read = false,
                    why = listOf("Событие по вашей заявке"))
            }
    }

}
