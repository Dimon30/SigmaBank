package ru.smartcredit.api.assessment

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.integration.SourceCode
import java.time.OffsetDateTime
import java.util.UUID

/** Сохранённые ответы внешних источников и их доступность. Запись использует транзакцию вызывающего сценария. */
@Repository
class SourceResultRepository(private val jdbc: JdbcClient, private val json: Jsonb, private val lease: ru.smartcredit.api.runtime.ConveyorLease, private val tx: org.springframework.transaction.support.TransactionTemplate) {
    fun saveSource(applicationId: UUID, source: SourceCode, status: String, payload: Any?, latencyMs: Long, error: String?) = tx.executeWithoutResult {
        lease.fence()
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
}
