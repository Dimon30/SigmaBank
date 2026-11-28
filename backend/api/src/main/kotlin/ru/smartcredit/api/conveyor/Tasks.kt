package ru.smartcredit.api.conveyor

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Duration
import java.util.UUID
import java.time.OffsetDateTime
import ru.smartcredit.api.observability.RuntimeMetrics

enum class Stage { CHECK, ENRICH, ASSESS, DISBURSE }

data class ConveyorTask(
    val id: Long, val applicationId: UUID, val stage: Stage, val attempts: Int,
    val runAt: OffsetDateTime = OffsetDateTime.now(),
    val claimedAt: OffsetDateTime = OffsetDateTime.now(),
    val leaseToken: UUID? = null,
)

@ConfigurationProperties("app.conveyor")
data class ConveyorProperties(
    val enabled: Boolean = true,
    val pollIntervalMs: Long = 500,
    val batchSize: Int = 5,
    /** Пауза между этапами — чтобы на демо было видно движение заявки. */
    val stageDelay: Duration = Duration.ofSeconds(2),
    /** Сколько раз пробуем получить ответ обязательного источника, прежде чем передать заявку специалисту. */
    val sourceAttempts: Int = 3,
    val retryBackoff: Duration = Duration.ofSeconds(3),
    val maxTaskAttempts: Int = 5,
)

/**
 * Очередь задач в PostgreSQL. Задача создаётся в одной транзакции со сменой статуса (transactional outbox);
 * воркеры забирают задачи через FOR UPDATE SKIP LOCKED, поэтому их можно запускать несколько.
 */
@Repository
class TaskRepository(private val jdbc: JdbcClient, private val metrics: RuntimeMetrics) {

    fun enqueue(applicationId: UUID, stage: Stage, delay: Duration = Duration.ZERO) {
        jdbc.sql(
            "insert into process_tasks (application_id, stage, run_at) values (:app, :stage, now() + make_interval(secs => :delay))",
        ).param("app", applicationId).param("stage", stage.name).param("delay", delay.toMillis() / 1000.0).update()
        metrics.committed { metrics.duration("conveyor.scheduled.delay", stage.name, delay) }
    }

    fun claim(worker: String, limit: Int): List<ConveyorTask> = jdbc.sql(
        """
        update process_tasks set state = 'RUNNING', locked_by = :worker, locked_at = now(), lease_token = :token, attempts = attempts + 1, updated_at = now()
        where id in (
            select id from process_tasks
            where state = 'PENDING' and run_at <= now()
            order by run_at
            limit :limit
            for update skip locked
        )
        returning id, application_id, stage, attempts, run_at, locked_at, lease_token
        """,
    ).param("worker", worker).param("limit", limit).param("token",UUID.randomUUID()).query { rs, _ ->
        ConveyorTask(rs.getLong("id"), rs.getObject("application_id", UUID::class.java), Stage.valueOf(rs.getString("stage")), rs.getInt("attempts"),
            rs.getObject("run_at", OffsetDateTime::class.java), rs.getObject("locked_at", OffsetDateTime::class.java), rs.getObject("lease_token",UUID::class.java))
    }.list()

    fun heartbeat(task: ConveyorTask): Boolean = jdbc.sql("update process_tasks set locked_at=now() where id=:id and lease_token=:token and state='RUNNING' and locked_at>now()-interval '2 minutes'")
        .param("id",task.id).param("token",task.leaseToken).update()==1

    fun acknowledge(task: ConveyorTask, state: String, error: String? = null, delay: Duration = Duration.ZERO): Boolean = jdbc.sql("""update process_tasks set state=:state,
        locked_by=null,lease_token=null,last_error=:error,run_at=now()+make_interval(secs=>:delay),updated_at=now()
        where id=:id and lease_token=:token and state='RUNNING' and locked_at>now()-interval '2 minutes'""")
        .param("id",task.id).param("token",task.leaseToken).param("state",state).param("error",error?.take(1000)).param("delay",delay.toMillis()/1000.0).update()==1

    fun done(id: Long) {
        jdbc.sql("update process_tasks set state = 'DONE', locked_by = null, updated_at = now() where id = :id").param("id", id).update()
    }

    fun retry(id: Long, error: String?, delay: Duration) {
        jdbc.sql(
            """
            update process_tasks set state = 'PENDING', locked_by = null, last_error = :error,
                   run_at = now() + make_interval(secs => :delay), updated_at = now()
            where id = :id
            """,
        ).param("id", id).param("error", error?.take(1000)).param("delay", delay.toMillis() / 1000.0).update()
    }

    fun fail(id: Long, error: String?) {
        jdbc.sql("update process_tasks set state = 'FAILED', locked_by = null, last_error = :error, updated_at = now() where id = :id")
            .param("id", id).param("error", error?.take(1000)).update()
    }

    /** Задачи, «зависшие» после падения воркера, возвращаются в очередь. */
    fun reapStale(olderThan: Duration): Int = jdbc.sql(
        """
        update process_tasks set state = 'PENDING', locked_by = null, updated_at = now()
        where state = 'RUNNING' and locked_at < now() - make_interval(secs => :age)
        """,
    ).param("age", olderThan.toSeconds().toDouble()).update()

    fun pendingCount(applicationId: UUID): Long =
        jdbc.sql("select count(*) from process_tasks where application_id = :app and state in ('PENDING', 'RUNNING')")
            .param("app", applicationId).query(Long::class.java).single()
}
