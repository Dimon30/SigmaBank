package ru.smartcredit.api.runtime

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap

interface BackgroundHandler {
    val kind: String
    val role: String
    fun execute(job: BackgroundJob)
    fun lockParentForFailure(job: BackgroundJob) {}
    fun exhausted(job: BackgroundJob) {}
}

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name=["app.background.enabled"],havingValue="true",matchIfMissing=true)
class BackgroundJobRunner(private val jobs: BackgroundJobs, private val handlers: List<BackgroundHandler>, private val runtime: RuntimeRole) {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val active = ConcurrentHashMap<String, BackgroundJob>()
    private val log = LoggerFactory.getLogger(javaClass)
    @Volatile private var stopping = false
    @Scheduled(fixedDelay = 500)
    fun poll() {
        if (stopping) return
        handlers.filter { runtime.runs(it.role) }.forEach { handler ->
            // One expensive operation per kind and replica; scale replicas independently.
            if (active.containsKey(handler.kind)) return@forEach
            val job = jobs.claim(handler.kind) ?: return@forEach
            active[handler.kind] = job
            executor.submit {
                try { handler.execute(job) } catch (e: Exception) {
                    log.error("Background job {} ({}) failed",job.id,job.kind,e)
                    jobs.failed(job, lockParent = { handler.lockParentForFailure(job) }) { handler.exhausted(job) }
                } finally { active.remove(handler.kind,job) }
            }
        }
    }
    @Scheduled(fixedDelay = 20_000)
    fun heartbeat() { active.values.forEach { jobs.heartbeat(it) } }
    @PreDestroy fun stop() { stopping=true; executor.close() }
}
