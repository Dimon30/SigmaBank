package ru.smartcredit.api.assessment

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import org.springframework.jdbc.core.RowMapper
import java.time.OffsetDateTime
import java.util.UUID

/** Решения и связанные с ними предложения и запросы информации. Запись использует транзакцию вызывающего сценария. */
@Repository
class CreditDecisionRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    fun saveDecision(
        applicationId: UUID, d: PolicyDecision, decidedBy: String, employeeId: UUID?, scoringId: Long?, comment: String? = null,
    ): Long = jdbc.sql(
        """
        insert into decisions (application_id, outcome, decided_by, employee_id, policy_version, scoring_id, recommendation,
                               reasons, client_message, metrics, comment)
        values (:app, :outcome, :by, :employee, :policy, :scoring, :recommendation, cast(:reasons as jsonb), :message,
                cast(:metrics as jsonb), :comment)
        returning id
        """,
    )
        .param("app", applicationId).param("outcome", d.outcome.name).param("by", decidedBy).param("employee", employeeId)
        .param("policy", CreditPolicy.VERSION).param("scoring", scoringId).param("recommendation", d.recommendation?.name)
        .param("reasons", json.write(d.reasons)).param("message", d.clientMessage)
        .param("metrics", json.write(d.metrics + mapOf("offer" to d.offer))).param("comment", comment)
        .query(Long::class.java).single()

    private val decisionMapper = RowMapper { rs, _ ->
        StoredDecision(
            rs.getLong("id"), Outcome.valueOf(rs.getString("outcome")), rs.getString("decided_by"),
            rs.getObject("employee_id", UUID::class.java), rs.getString("policy_version"),
            rs.getObject("scoring_id", java.lang.Long::class.java)?.toLong(),
            rs.getString("recommendation")?.let(Outcome::valueOf), rs.getString("reasons"), rs.getString("client_message"),
            rs.getString("metrics"), rs.getString("comment"), rs.getObject("created_at", OffsetDateTime::class.java),
        )
    }

    fun latestDecision(applicationId: UUID): StoredDecision? =
        jdbc.sql("select * from decisions where application_id = :app order by id desc limit 1")
            .param("app", applicationId).query(decisionMapper).optional().orElse(null)

    fun decisions(applicationId: UUID): List<StoredDecision> =
        jdbc.sql("select * from decisions where application_id = :app order by id").param("app", applicationId)
            .query(decisionMapper).list()

    fun saveOffer(applicationId: UUID, decisionId: Long, productId: UUID, o: OfferTerms, ttlDays: Long = 14): Long {
        jdbc.sql("update offers set state = 'WITHDRAWN' where application_id = :app and state = 'ACTIVE'")
            .param("app", applicationId).update()
        return jdbc.sql(
            """
            insert into offers (application_id, decision_id, product_id, amount, term_months, rate, monthly_payment, expires_at)
            values (:app, :decision, :product, :amount, :term, :rate, :payment, now() + make_interval(days => :ttl))
            returning id
            """,
        )
            .param("app", applicationId).param("decision", decisionId).param("product", productId).param("amount", o.amount)
            .param("term", o.termMonths).param("rate", o.rate).param("payment", o.monthlyPayment).param("ttl", ttlDays.toInt())
            .query(Long::class.java).single()
    }

    fun latestOffer(applicationId: UUID): StoredOffer? =
        jdbc.sql("select * from offers where application_id = :app order by id desc limit 1").param("app", applicationId)
            .query { rs, _ ->
                StoredOffer(
                    rs.getLong("id"), rs.getLong("decision_id"), rs.getObject("product_id", UUID::class.java),
                    rs.getBigDecimal("amount"), rs.getInt("term_months"), rs.getBigDecimal("rate"),
                    rs.getBigDecimal("monthly_payment"), rs.getString("state"),
                    rs.getObject("expires_at", OffsetDateTime::class.java), rs.getObject("created_at", OffsetDateTime::class.java),
                )
            }.optional().orElse(null)

    fun setOfferState(offerId: Long, from: String, to: String): Boolean =
        jdbc.sql("update offers set state = :to where id = :id and state = :from")
            .param("id", offerId).param("from", from).param("to", to).update() == 1

    fun saveInfoRequest(applicationId: UUID, requestedBy: String, employeeId: UUID?, draft: InfoRequestDraft): Long {
        jdbc.sql("update info_requests set state = 'CANCELLED' where application_id = :app and state = 'OPEN'")
            .param("app", applicationId).update()
        return jdbc.sql(
            """
            insert into info_requests (application_id, requested_by, employee_id, reason_code, question, required_documents)
            values (:app, :by, :employee, :reason, :question, cast(:docs as jsonb))
            returning id
            """,
        )
            .param("app", applicationId).param("by", requestedBy).param("employee", employeeId)
            .param("reason", draft.reasonCode).param("question", draft.question).param("docs", json.write(draft.requiredDocuments))
            .query(Long::class.java).single()
    }

    fun latestInfoRequest(applicationId: UUID): StoredInfoRequest? =
        jdbc.sql("select * from info_requests where application_id = :app order by id desc limit 1").param("app", applicationId)
            .query { rs, _ ->
                StoredInfoRequest(
                    rs.getLong("id"), rs.getString("requested_by"), rs.getObject("employee_id", UUID::class.java),
                    rs.getString("reason_code"), rs.getString("question"), rs.getString("required_documents"),
                    rs.getString("answer"), rs.getString("state"), rs.getObject("created_at", OffsetDateTime::class.java),
                    rs.getObject("answered_at", OffsetDateTime::class.java),
                )
            }.optional().orElse(null)

    fun answerInfoRequest(id: Long, answer: String): Boolean =
        jdbc.sql("update info_requests set answer = :answer, state = 'ANSWERED', answered_at = now() where id = :id and state = 'OPEN'")
            .param("id", id).param("answer", answer).update() == 1

    /** Отвечал ли клиент на запрос документов по этой заявке (в Ф4 — ещё и загрузил документы). */
    fun documentsProvided(applicationId: UUID): Boolean =
        jdbc.sql("select count(*) from info_requests where application_id = :app and reason_code = 'DOCUMENTS_REQUIRED' and state = 'ANSWERED'")
            .param("app", applicationId).query(Long::class.java).single() > 0
}
