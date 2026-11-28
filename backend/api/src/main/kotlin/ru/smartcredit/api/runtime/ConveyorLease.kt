package ru.smartcredit.api.runtime



import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Bound to the worker thread; locking the task fences all business writes in that transaction. */
@Component
class ConveyorLease(private val jdbc: JdbcClient) {
    private val current = ThreadLocal<Pair<Long, java.util.UUID?>>()
    fun <T> within(id: Long, token: java.util.UUID?, action: () -> T): T {
        current.set(id to token)
        return try { action() } finally { current.remove() }
    }
    fun fence() {
        val task=current.get() ?: return
        val token=task.second ?: return
        val valid=jdbc.sql("""select id from process_tasks where id=:id and lease_token=:token
            and state='RUNNING' and locked_at>now()-interval '2 minutes' for update""")
            .param("id",task.first).param("token",token).query(Long::class.java).optional().isPresent
        check(valid) { "Task lease expired" }
    }
}
