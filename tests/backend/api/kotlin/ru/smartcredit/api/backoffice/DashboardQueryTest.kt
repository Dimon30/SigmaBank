package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.backoffice.query.DashboardBreakdownQuery
import ru.smartcredit.api.backoffice.query.DashboardCohortQuery
import ru.smartcredit.api.backoffice.query.DashboardDecisions
import ru.smartcredit.api.backoffice.query.DashboardJourneyQuery
import ru.smartcredit.api.backoffice.query.DashboardQueueQuery
import ru.smartcredit.api.backoffice.query.dashboardShare
import java.time.OffsetDateTime
import java.util.UUID

@Transactional
class DashboardQueryTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var cohorts: DashboardCohortQuery
    @Autowired private lateinit var journeys: DashboardJourneyQuery
    @Autowired private lateinit var breakdowns: DashboardBreakdownQuery
    @Autowired private lateinit var queue: DashboardQueueQuery

    private val headId: UUID get() = jdbc.sql("select id from users where login = 'head'").query(UUID::class.java).single()

    private val since = OffsetDateTime.parse("2100-01-01T00:00:00Z")

    @Test
    fun `когорта отправки считает первое итоговое решение а продуктовая воронка дату создания`() {
        val oldDraft = application(since.minusDays(5), since.plusDays(1))
        val manual = application(since.plusDays(1), since.plusDays(2))
        val unsent = application(since.plusDays(1), null)
        decision(oldDraft, "APPROVED", "SYSTEM", since.plusDays(1).plusSeconds(95))
        decision(oldDraft, "REJECTED", "EMPLOYEE", since.plusDays(1).plusMinutes(10))
        decision(manual, "INFO_REQUESTED", "SYSTEM", since.plusDays(2).plusSeconds(10))
        decision(manual, "REJECTED", "EMPLOYEE", since.plusDays(2).plusSeconds(125))
        event(oldDraft, "SCORING", since.plusDays(1))
        event(oldDraft, "SCORING", since.plusDays(1).plusSeconds(1))
        productEvent(unsent, "FORM_STEP_VIEWED", "review")
        productEvent(unsent, "FORM_STEP_VIEWED", "review")
        productEvent(oldDraft, "OFFER_DECLINE_REASON", "rate")
        productEvent(oldDraft, "OFFER_DECLINE_REASON", "rate")

        val cohort = cohorts.load(since, headId)
        assertThat(cohort.submitted).isEqualTo(2)
        assertThat(cohort.decisions).isEqualTo(DashboardDecisions(2, 1, 1, 0, 1, 95, 2))
        assertThat(cohort.funnel.map { it.count }).containsExactly(2, 1, 2, 1, 0, 0, 0)
        assertThat(cohort.funnel[1].share).isEqualByComparingTo("0.5")
        assertThat(cohort.issuedCount).isZero()
        assertThat(cohort.issuedAmount).isZero()
        val journey = journeys.load(since, headId)
        assertThat(journey.funnel.map { it.count }).containsExactly(2, 1, 1, 1, 0, 0)
        assertThat(journey.funnel[1].share).isEqualByComparingTo("0.5")
        assertThat(journey.declineReasons).containsExactly(ReasonStat("rate", "Высокая ставка", 1))
    }

    @Test
    fun `доступность учитывает отсутствие данных а задержка только успешные ответы`() {
        val answered = application(since, since)
        val missing = application(since, since)
        val failed = application(since, since)
        source(answered, "OK", 123)
        source(missing, "NOT_FOUND", 900)
        source(failed, "UNAVAILABLE", 5000)
        val reasons = """[{"code":"CURRENT_OVERDUE"},{"code":"CURRENT_OVERDUE"},{"code":"UNKNOWN"}]"""
        decision(answered, "REJECTED", "SYSTEM", since.plusSeconds(10), reasons)
        decision(missing, "REJECTED", "EMPLOYEE", since.plusMinutes(2), reasons)

        val breakdown = breakdowns.load(since, headId)
        val bki = breakdown.sources.single()
        assertThat(bki.calls).isEqualTo(3)
        assertThat(bki.answered).isEqualTo(2)
        assertThat(bki.unavailable).isEqualTo(1)
        assertThat(bki.availability).isEqualByComparingTo("0.667")
        assertThat(bki.averageLatencyMs).isEqualTo(123)
        assertThat(breakdown.reasons).containsExactly(ReasonStat("CURRENT_OVERDUE", "Текущая просрочка", 1))
        assertThat(dashboardShare(0, 0)).isNull()
        val empty = cohorts.load(since.plusYears(1), headId)
        assertThat(empty.decisions).isEqualTo(DashboardDecisions(0, 0, 0, 0, 0, null, null))
    }

    @Test
    fun `SLA отсчитывается от последнего входа в ручное рассмотрение`() {
        val before = queue.current(headId)
        val id = application(since, null)
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', updated_at = now() - interval '12 hours' where id = :id")
            .param("id", id).update()
        event(id, "MANUAL_REVIEW", OffsetDateTime.now().minusHours(10))
        event(id, "MANUAL_REVIEW", OffsetDateTime.now().minusHours(1))
        val current = queue.current(headId)
        assertThat(current.waitingSpecialist).isEqualTo(before.waitingSpecialist + 1)
        assertThat(current.overdue).isEqualTo(before.overdue)
    }

    private fun application(created: OffsetDateTime, submitted: OffsetDateTime?): UUID {
        val id = UUID.randomUUID()
        jdbc.sql("""insert into applications (id, number, company_id, applicant_id, status, created_at, submitted_at)
            select :id, :number, company_id, id, 'DRAFT', :created, :submitted from users where login = 'demo-coffee'""")
            .param("id", id).param("number", "D-${id.toString().take(20)}")
            .param("created", created).param("submitted", submitted).update()
        return id
    }

    private fun decision(id: UUID, outcome: String, by: String, at: OffsetDateTime, reasons: String = "[]") {
        jdbc.sql("""insert into decisions (application_id, outcome, decided_by, policy_version, reasons, client_message, created_at)
            values (:id, :outcome, :by, 'test', cast(:reasons as jsonb), 'Решение', :at)""")
            .param("id", id).param("outcome", outcome).param("by", by).param("reasons", reasons).param("at", at).update()
    }

    private fun event(id: UUID, status: String, at: OffsetDateTime) {
        jdbc.sql("""insert into application_events (application_id, company_id, type, to_status, actor_type, created_at)
            select id, company_id, 'STATUS_CHANGED', :status, 'SYSTEM', :at from applications where id = :id""")
            .param("id", id).param("status", status).param("at", at).update()
    }

    private fun productEvent(id: UUID, type: String, step: String) {
        jdbc.sql("""insert into product_events (application_id, company_id, user_id, event_type, step, created_at)
            select id, company_id, applicant_id, :type, :step, :at from applications where id = :id""")
            .param("id", id).param("type", type).param("step", step).param("at", since).update()
    }

    private fun source(id: UUID, status: String, latency: Int) {
        jdbc.sql("""insert into integration_results (application_id, source, status, latency_ms, created_at)
            values (:id, 'BKI', :status, :latency, :at)""")
            .param("id", id).param("status", status).param("latency", latency).param("at", since).update()
    }
}
