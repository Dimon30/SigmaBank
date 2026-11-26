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

internal object ApplicationOffers {
    fun offers(ctx: FeedContext, apps: List<Application>): List<FeedCard> = buildList {
        val turnover = ctx.turnover
        if (ctx.bankClient == true && turnover != null) {
            val limit = turnover.multiply(BigDecimal("0.5")).min(BigDecimal(5_000_000))
                .divide(BigDecimal(50_000), 0, RoundingMode.DOWN).multiply(BigDecimal(50_000))
            if (limit >= BigDecimal(100_000)) {
                add(FeedCard("offer:overdraft", FeedKind.OFFER, "Предварительно одобрен овердрафт до ${ru.smartcredit.api.common.MoneyFormat.rub(limit)}",
                    "Лимит на расчётном счёте на случай, если покупатели задерживают оплату. Проценты — только за использованные деньги.",
                    "/credit", "Подобрать кредит", OffsetDateTime.now().minusHours(6), pinned = false, read = false,
                    why = listOf("Вы клиент банка: средние поступления на счёт — ${ru.smartcredit.api.common.MoneyFormat.rub(turnover)} в месяц")))
            }
        }
        apps.firstOrNull { it.status == ApplicationStatus.COUNTER_OFFER }?.let { a ->
            add(FeedCard("offer:collateral:${a.id}", FeedKind.OFFER, "Нужна полная сумма? Рассмотрите кредит с залогом",
                "С залогом нагрузка оценивается мягче, а ставка ниже. Подберите продукт под ту же задачу.",
                "/credit", "Подобрать продукт", a.updatedAt.minusMinutes(1), pinned = false, read = false,
                why = listOf("По вашей заявке ${a.number} банк предложил меньшую сумму")))
        }
    }

}
