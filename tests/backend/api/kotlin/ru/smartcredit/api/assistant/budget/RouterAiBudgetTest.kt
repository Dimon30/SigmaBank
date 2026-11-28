package ru.smartcredit.api.assistant.budget

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.ResourceLock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.jdbc.Sql
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@ResourceLock("router-ai-budget")
@Sql(statements = ["truncate router_ai_reservations, router_ai_budget_days"])
@Sql(statements = ["truncate router_ai_reservations, router_ai_budget_days"], executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class RouterAiBudgetTest : ApiTest() {
    @Autowired private lateinit var budget: RouterAiBudget
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var tx: TransactionTemplate

    private val model = "test/text-only"
    private fun amount(value: String) = BigDecimal(value)

    @Test
    fun `concurrent generators share one daily limit and settlement frees only its own difference once`() {
        val reservations = concurrent(9) { budget.reserve(model, amount("100")) }.filterNotNull()
        assertThat(reservations).hasSize(6)
        assertThat(budget.reserve(model, amount("0.000001"))).isNull()
        concurrent(4) { budget.settle(reservations.first(), amount("1.012345678901")) }
        budget.settle(reservations.first(), BigDecimal.ZERO)
        assertThat(budget.reserve(model, amount("98.9876543211"))).isNull()
        assertThat(budget.reserve(model, amount("98.987654321099"))).isNotNull()
        assertThat(currentSpend()).isEqualByComparingTo("600")
    }

    @Test
    fun `durable reservation survives the business rollback and another instance observes the same limit`() {
        val reserved = tx.execute { status ->
            val id = budget.reserve(model, amount("600"))
            status.setRollbackOnly()
            id
        }
        assertThat(reserved).isNotNull()
        // Другой экземпляр с ошибочно завышенной конфигурацией видит тот же журнал PostgreSQL.
        val restarted = RouterAiBudget(jdbc, amount("900"))
        assertThat(restarted.reserve(model, BigDecimal.ONE)).isNull()
        restarted.settle(requireNotNull(reserved), amount("-1"))
        assertThat(currentSpend()).isEqualByComparingTo("600")
        restarted.settle(reserved, amount("599"))
        assertThat(restarted.reserve(model, BigDecimal.ONE)).isNotNull()
        assertThat(restarted.reserve(model, amount("0.01"))).isNull()
    }

    @Test
    fun `a lower or zero limit is honored before any dispatch`() {
        val limited = RouterAiBudget(jdbc, amount("12.50"))
        assertThat(limited.reserve(model, BigDecimal.ZERO)).isNull()
        assertThat(limited.reserve(model, amount("12.5001"))).isNull()
        assertThat(limited.reserve(model, amount("12.49"))).isNotNull()
        assertThat(limited.reserve(model, amount("0.011"))).isNull()
        assertThat(limited.reserve(model, amount("0.01"))).isNotNull()
        assertThat(RouterAiBudget(jdbc, BigDecimal.ZERO).reserve(model, BigDecimal.ONE)).isNull()
    }

    @Test
    fun `late settlement affects its original Moscow day and above-quote cost blocks that day`() {
        val yesterday = "(statement_timestamp() at time zone 'Europe/Moscow')::date - 1"
        jdbc.sql("insert into router_ai_budget_days(budget_day, committed_rub) values ($yesterday, 600)").update()
        val prior = UUID.randomUUID()
        jdbc.sql("""insert into router_ai_reservations(id, budget_day, model, max_cost_rub)
                values (:id, $yesterday, 'test/earlier-call', 600)""").param("id", prior).update()

        val today = requireNotNull(budget.reserve(model, amount("5")))
        budget.settle(prior, amount("0.7"))
        assertThat(currentSpend()).isEqualByComparingTo("5")
        assertThat(jdbc.sql("select committed_rub from router_ai_budget_days where budget_day = $yesterday")
            .query(BigDecimal::class.java).single()).isEqualByComparingTo("0.7")

        budget.settle(today, amount("5.01"))
        assertThat(currentSpend()).isEqualByComparingTo("5.01")
        assertThat(budget.reserve(model, BigDecimal.ONE)).isNull()
    }

    private fun currentSpend(): BigDecimal = jdbc.sql("""select committed_rub from router_ai_budget_days
        where budget_day = (statement_timestamp() at time zone 'Europe/Moscow')::date""")
        .query(BigDecimal::class.java).single()

    private fun <T> concurrent(count: Int, action: () -> T): List<T> {
        val pool = Executors.newFixedThreadPool(count)
        val start = CountDownLatch(1)
        return try {
            val futures = List(count) { pool.submit<T> { start.await(); action() } }
            start.countDown()
            futures.map { it.get(20, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }
}
