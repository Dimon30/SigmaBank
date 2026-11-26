package ru.smartcredit.api.conveyor

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.net.InetAddress
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import ru.smartcredit.api.observability.RuntimeMetrics

/** Результат выполнения этапа: готово или повторить позже (например, источник не ответил). */
sealed interface StageOutcome {
    data object Done : StageOutcome
    data class RetryLater(val reason: String, val delay: Duration) : StageOutcome
}

/** Воркер конвейера: забирает задачи из очереди и выполняет этапы заявки. */
@Component
class ConveyorWorker(
    private val tasks: TaskRepository,
    private val stages: ConveyorStages,
    private val failureHandler: ConveyorFailureHandler,
    private val props: ConveyorProperties,
    private val metrics: RuntimeMetrics,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val workerId = "${runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("api")}-${UUID.randomUUID().toString().take(8)}"
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val capacity = Semaphore(props.batchSize)

    /** Забираем задачи по числу свободных слотов: медленный источник одной заявки не задерживает остальные. */
    @Scheduled(fixedDelayString = "\${app.conveyor.poll-interval-ms:500}")
    fun poll() {
        if (!props.enabled) return
        val free = capacity.availablePermits()
        if (free == 0) return
        tasks.claim(workerId, free).forEach { task ->
            capacity.acquire()
            executor.submit {
                try {
                    process(task)
                } finally {
                    capacity.release()
                }
            }
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    fun reap() {
        val returned = tasks.reapStale(Duration.ofMinutes(2))
        if (returned > 0) log.warn("Возвращено в очередь зависших задач: {}", returned)
    }

    private fun process(task: ConveyorTask) {
        val started = System.nanoTime()
        metrics.duration("conveyor.queue.wait", task.stage.name, java.time.Duration.between(task.runAt, task.claimedAt))
        var result = "error"
        try {
            when (val outcome = stages.run(task)) {
                StageOutcome.Done -> { tasks.done(task.id); result = "done" }
                is StageOutcome.RetryLater -> {
                    tasks.retry(task.id, outcome.reason, outcome.delay)
                    result = "retry"
                    metrics.duration("conveyor.retry.delay", task.stage.name, outcome.delay)
                }
            }
        } catch (e: Exception) {
            log.error("Этап {} заявки {} упал (попытка {})", task.stage, task.applicationId, task.attempts, e)
            if (task.attempts >= props.maxTaskAttempts) {
                tasks.fail(task.id, e.message)
                runCatching { failureHandler.escalate(task, e.message ?: e.javaClass.simpleName) }
                    .onFailure { log.error("Не удалось передать заявку {} специалисту", task.applicationId, it) }
            } else {
                val delay = props.retryBackoff.multipliedBy(task.attempts.toLong())
                tasks.retry(task.id, e.message, delay)
                metrics.duration("conveyor.retry.delay", task.stage.name, delay)
                result = "retry"
            }
        } finally {
            metrics.elapsed("conveyor.stage", task.stage.name, result, started)
        }
    }
}
