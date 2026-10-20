package ru.smartcredit.api.assessment

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.integration.SourceCode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class StoredSourceResult(
    val source: SourceCode,
    val status: String,
    val payload: String?,
    val latencyMs: Int?,
    val error: String?,
    val createdAt: OffsetDateTime,
)

data class StoredScoring(
    val id: Long,
    val modelVersion: String,
    val score: Int,
    val grade: String,
    val pd: BigDecimal,
    val factors: String,
    val inputs: String,
    val createdAt: OffsetDateTime,
)

data class StoredDecision(
    val id: Long,
    val outcome: Outcome,
    val decidedBy: String,
    val employeeId: UUID?,
    val policyVersion: String,
    val scoringId: Long?,
    val recommendation: Outcome?,
    val reasons: String,
    val clientMessage: String,
    val metrics: String,
    val comment: String?,
    val createdAt: OffsetDateTime,
)

data class StoredOffer(
    val id: Long,
    val decisionId: Long,
    val productId: UUID,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
    val state: String,
    val expiresAt: OffsetDateTime,
    val createdAt: OffsetDateTime,
)

data class StoredInfoRequest(
    val id: Long,
    val requestedBy: String,
    val employeeId: UUID?,
    val reasonCode: String,
    val question: String,
    val requiredDocuments: String,
    val answer: String?,
    val state: String,
    val createdAt: OffsetDateTime,
    val answeredAt: OffsetDateTime?,
)

/** Результаты конвейера по заявке: ответы источников, скоринг, решения, предложения, запросы информации. */
@Repository
class AssessmentRepository(private val jdbc: JdbcClient, private val json: Jsonb) {

    fun saveSource(applicationId: UUID, source: SourceCode, status: String, payload: Any?, latencyMs: Long, error: String?) {
        jdbc.sql(
            """
            insert into integration_results (application_id, source, status, payload, latency_ms, error)
            values (:app, :source, :status, cast(:payload as jsonb), :latency, :error)
            on conflict (application_id, source) do update set status = excluded.status, payload = excluded.payload,
                latency_ms = excluded.latency_ms, error = excluded.error, created_at = now()
            """,
        )
            .param("app", applicationId).param("source", source.name).param("status", status)
            .param("payload", payload?.let(json::write)).param("latency", latencyMs.toInt()).param("error", error)
            .update()
    }

    fun sources(applicationId: UUID): List<StoredSourceResult> =
        jdbc.sql("select * from integration_results where application_id = :app order by id").param("app", applicationId)
            .query { rs, _ ->
                StoredSourceResult(
                    SourceCode.valueOf(rs.getString("source")), rs.getString("status"), rs.getString("payload"),
                    rs.getObject("latency_ms", Integer::class.java)?.toInt(), rs.getString("error"),
                    rs.getObject("created_at", OffsetDateTime::class.java),
                )
            }.list()

    fun saveScoring(applicationId: UUID, result: ScoreResult, inputs: AssessmentInput): Long =
        jdbc.sql(
            """
            insert into scoring_results (application_id, model_version, score, grade, pd, factors, inputs)
            values (:app, :model, :score, :grade, :pd, cast(:factors as jsonb), cast(:inputs as jsonb))
            returning id
            """,
        )
            .param("app", applicationId).param("model", result.modelVersion).param("score", result.score)
            .param("grade", result.grade.name).param("pd", result.grade.pd).param("factors", json.write(result.factors))
            .param("inputs", json.write(inputs))
            .query(Long::class.java).single()

    fun latestScoring(applicationId: UUID): StoredScoring? =
        jdbc.sql("select * from scoring_results where application_id = :app order by id desc limit 1")
            .param("app", applicationId)
            .query { rs, _ ->
                StoredScoring(
                    rs.getLong("id"), rs.getString("model_version"), rs.getInt("score"), rs.getString("grade"),
                    rs.getBigDecimal("pd"), rs.getString("factors"), rs.getString("inputs"),
                    rs.getObject("created_at", OffsetDateTime::class.java),
                )
            }.optional().orElse(null)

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
