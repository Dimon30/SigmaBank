package ru.smartcredit.api.assistant.budget

import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.util.UUID

/** Дата учёта — московская дата начала вызова по часам PostgreSQL. */
@Service
class RouterAiBudget(
    private val jdbc: JdbcClient,
    @Value("\${app.llm.router-ai.daily-limit-rub:600}") dailyLimitRub: BigDecimal,
) {
    private val limit = dailyLimitRub.coerceIn(BigDecimal.ZERO, BigDecimal("600"))

    /** Вызывается до отправки HTTP. Резерв переживает сбой и откат внешней бизнес-транзакции. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun reserve(model: String, maxCostRub: BigDecimal): UUID? {
        if (model.isBlank() || maxCostRub.signum() <= 0 || maxCostRub > limit) return null
        val id = UUID.randomUUID()
        return jdbc.sql(
            """
            with admitted as (
                insert into router_ai_budget_days as d(budget_day, committed_rub)
                values ((statement_timestamp() at time zone 'Europe/Moscow')::date, :cost)
                on conflict (budget_day) do update
                    set committed_rub = d.committed_rub + excluded.committed_rub
                    where not d.quote_exceeded and d.committed_rub + excluded.committed_rub <= :limit
                returning budget_day
            )
            insert into router_ai_reservations(id, budget_day, model, max_cost_rub)
            select :id, budget_day, :model, :cost from admitted
            returning id
            """,
        ).param("cost", maxCostRub).param("limit", limit).param("id", id).param("model", model)
            .query(UUID::class.java).optional().orElse(null)
    }

    /** Только подтверждённая поставщиком стоимость в рублях. Отсутствие settle сохраняет весь резерв. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun settle(id: UUID, actualRub: BigDecimal) {
        if (actualRub.signum() < 0) return
        jdbc.sql(
            """
            with finalized as (
                update router_ai_reservations
                set actual_cost_rub = :actual, settled_at = clock_timestamp()
                where id = :id and actual_cost_rub is null
                returning budget_day, max_cost_rub
            )
            update router_ai_budget_days as d
            set committed_rub = d.committed_rub - f.max_cost_rub + :actual,
                quote_exceeded = d.quote_exceeded or :actual > f.max_cost_rub
            from finalized f where d.budget_day = f.budget_day
            """,
        ).param("actual", actualRub).param("id", id).update()
    }
}
