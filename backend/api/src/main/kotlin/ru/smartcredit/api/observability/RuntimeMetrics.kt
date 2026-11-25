package ru.smartcredit.api.observability

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID
import java.time.OffsetDateTime

/** Только ограниченные теги: без ID заявок, ИНН, URL с параметрами и текста ошибок. */
@Component
class RuntimeMetrics(
    private val registry: MeterRegistry,
    private val jdbc: JdbcClient,
    @Value("\${APP_COMMIT:unknown}") commit: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val queue = AtomicReference<Map<String, Double>>(emptyMap())

    init {
        Gauge.builder("application.build", { 1.0 }).tag("commit", commit).register(registry)
        listOf("pending", "ready", "running", "failed", "oldest_ready_seconds", "manual_wait_seconds", "info_wait_seconds").forEach { name ->
            Gauge.builder("conveyor.queue.$name", queue) { it.get()[name] ?: Double.NaN }.register(registry)
        }
    }

    fun elapsed(name: String, component: String, result: String, started: Long) {
        Timer.builder(name).tags("component", component, "result", result)
            .publishPercentileHistogram().maximumExpectedValue(Duration.ofMinutes(5))
            .register(registry).record(System.nanoTime() - started, TimeUnit.NANOSECONDS)
    }

    fun duration(name: String, component: String, duration: Duration) {
        Timer.builder(name).tag("component", component).publishPercentileHistogram()
            .maximumExpectedValue(Duration.ofHours(24)).register(registry)
            .record(duration.coerceAtLeast(Duration.ZERO))
    }

    /** Метрики переходов публикуются только после успешного commit транзакции. */
    fun committed(action: () -> Unit) {
        val safe = { runCatching(action).onFailure { log.warn("Не удалось записать метрику", it) }; Unit }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = safe()
            })
        } else safe()
    }

    fun automaticCycle(applicationId: UUID, outcome: String, at: OffsetDateTime) {
        val start = jdbc.sql("""
            select max(created_at) from application_events
            where application_id = :id and actor_type = 'CLIENT' and to_status in ('SUBMITTED', 'CHECKING')
        """).param("id", applicationId).query(OffsetDateTime::class.java).optional().orElse(null)
        if (start != null) duration("conveyor.automatic.cycle", outcome, Duration.between(start, at))
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 10_000)
    fun refreshQueue() {
        try {
            val values = jdbc.sql("""
                select count(*) filter (where state = 'PENDING')::float8 as pending,
                       count(*) filter (where state = 'PENDING' and run_at <= now())::float8 as ready,
                       count(*) filter (where state = 'RUNNING')::float8 as running,
                       count(*) filter (where state = 'FAILED')::float8 as failed,
                       coalesce(max(extract(epoch from now() - run_at)) filter
                           (where state = 'PENDING' and run_at <= now()), 0)::float8 as oldest_ready_seconds
                from process_tasks where state != 'DONE'
            """).query { rs, _ ->
                listOf("pending", "ready", "running", "failed", "oldest_ready_seconds").associateWith { rs.getDouble(it) }
            }.single().toMutableMap()
            jdbc.sql("""
                select status, coalesce(max(extract(epoch from now() - updated_at)), 0)::float8 as seconds
                from applications where status in ('MANUAL_REVIEW', 'INFO_REQUESTED') group by status
            """).query { rs, _ -> rs.getString("status") to rs.getDouble("seconds") }.list().toMap().let {
                values["manual_wait_seconds"] = it["MANUAL_REVIEW"] ?: 0.0
                values["info_wait_seconds"] = it["INFO_REQUESTED"] ?: 0.0
            }
            queue.set(values)
        } catch (e: Exception) {
            queue.set(emptyMap()) // Недоступность данных не изображается нулевой очередью.
            log.warn("Не удалось обновить метрики очереди: {}", e.message)
        }
    }
}
