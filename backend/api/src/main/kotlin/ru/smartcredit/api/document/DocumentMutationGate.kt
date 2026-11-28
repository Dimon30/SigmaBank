package ru.smartcredit.api.document

import org.springframework.stereotype.Component
import java.sql.Connection
import java.util.concurrent.Semaphore
import javax.sql.DataSource

/** Shared PostgreSQL advisory lock coordinates document mutations with consistent backups. */
@Component
class DocumentMutationGate(private val dataSource: DataSource) {
    private val permits = Semaphore(4)
    private val depth = ThreadLocal.withInitial { 0 }

    fun <T> withMutation(block: () -> T): T {
        if (depth.get() > 0) {
            depth.set(depth.get() + 1)
            try { return block() } finally { depth.set(depth.get() - 1) }
        }
        permits.acquire()
        try {
            return dataSource.connection.use { connection ->
                lock(connection, "pg_advisory_lock_shared")
                depth.set(1)
                try { block() } finally {
                    depth.set(0)
                    lock(connection, "pg_advisory_unlock_shared")
                }
            }
        } finally {
            permits.release()
        }
    }

    private fun lock(connection: Connection, function: String) {
        connection.prepareStatement("select $function($LOCK_ID)").use { statement ->
            statement.executeQuery().use { it.next() }
        }
    }

    companion object { const val LOCK_ID = 88331473L }
}
