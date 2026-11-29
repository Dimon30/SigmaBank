package ru.smartcredit.api.events

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ClientApplicationVisibility
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.document.DocumentPermissionRepository
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import org.springframework.http.HttpStatus
import ru.smartcredit.api.common.Jsonb
import java.time.Instant
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/** Что получает подписчик: достаточно, чтобы интерфейс понял, какие данные обновить. */
data class StreamEvent(
    val eventId: Long,
    val applicationId: UUID,
    val type: String,
    val toStatus: String?,
    val at: String,
)

/**
 * Сквозная видимость (ADR-0005): событие пишется в журнал в той же транзакции, что и переход статуса;
 * после коммита PostgreSQL доставляет NOTIFY всем экземплярам api, и каждый рассылает событие своим
 * подписчикам по SSE. Клиент получает события своей компании, сотрудники банка — изменения с момента подачи.
 */
@Component
class EventStream(
    private val events: EventRepository,
    private val json: Jsonb,
    private val applications: ApplicationRepository,
    private val documentPermissions: DocumentPermissionRepository,
    private val clientVisibility: ClientApplicationVisibility,
    private val props: ru.smartcredit.api.config.AppProperties = ru.smartcredit.api.config.AppProperties(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private class Subscriber(
        val emitter: SseEmitter,
        val user: CurrentUser,
        val companyId: UUID?,
        @Volatile var cursor: Long,
        val expiresAt: Instant,
    ) {
        @Volatile var initialized = false
    }

    private val subscribers = ConcurrentHashMap<UUID, Subscriber>()
    private val dirty = AtomicBoolean(false)

    fun subscribe(user: CurrentUser, lastEventId: Long?, expiresAt: Instant = Instant.now().plusSeconds(1800)): SseEmitter {
        val companyId = when {
            user.isEmployee -> null
            user.role == Role.CLIENT -> user.requireCompany()
            else -> throw ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Поток событий недоступен для этой роли")
        }
        val emitter = SseEmitter(Duration.ofMinutes(30).toMillis())
        val id = UUID.randomUUID()
        // Reserve before querying the journal; concurrent reconnects cannot exceed either limit.
        val subscriber = Subscriber(emitter, user, companyId, lastEventId ?: 0, expiresAt)
        synchronized(subscribers) {
            if (subscribers.size >= props.events.maxSubscribers ||
                subscribers.values.count { it.user.id == user.id } >= props.events.maxPerUser) {
                throw ApiException(HttpStatus.TOO_MANY_REQUESTS, "STREAM_LIMIT", "Слишком много открытых потоков. Закройте лишние вкладки и повторите попытку.")
            }
            subscribers[id] = subscriber
        }
        emitter.onCompletion { subscribers.remove(id) }
        emitter.onTimeout { subscribers.remove(id) }
        emitter.onError { subscribers.remove(id) }
        try {
            if (lastEventId == null) subscriber.cursor = events.latestId()
            catchUp(id, subscriber)
            if (subscribers.containsKey(id)) emitter.send(SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON))
            subscriber.initialized = true
        } catch (ex: Exception) {
            subscribers.remove(id)
            emitter.completeWithError(ex)
            throw ex
        }
        return emitter
    }

    fun dispatch(@Suppress("UNUSED_PARAMETER") eventId: Long) {
        dirty.set(true)
    }

    @Scheduled(fixedDelay = 500)
    fun flushSignals() {
        if (dirty.getAndSet(false)) reconcile()
    }

    @Scheduled(fixedDelay = 2_000)
    fun reconcile() {
        subscribers.entries.filter { it.value.initialized }.groupBy { it.value.companyId }.forEach { (companyId, group) ->
            val cursor = group.minOf { it.value.cursor }
            // listSince фильтрует в SQL до limit: для банка — от события подачи, для клиента — по компании.
            val batch = events.listSince(cursor, companyId, BATCH_SIZE)
            group.forEach { (id, subscriber) -> deliver(id, subscriber, batch) }
        }
    }

    private fun catchUp(id: UUID, subscriber: Subscriber) {
        val batch = events.listSince(subscriber.cursor, subscriber.companyId, BATCH_SIZE)
        deliver(id, subscriber, batch)
    }

    private fun deliver(id: UUID, subscriber: Subscriber, batch: List<ApplicationEvent>) = synchronized(subscriber) {
        if (!active(id, subscriber)) return@synchronized
        val pending = batch.dropWhile { it.id <= subscriber.cursor }
        if (pending.isEmpty()) return@synchronized
        val user = subscriber.user
        val allowed = if (user.role == Role.CLIENT)
            clientVisibility.visibleIds(user, pending.map { it.applicationId }.distinct()) else emptySet()
        for (event in pending) {
            if (!active(id, subscriber)) break
            val visible = if (user.isEmployee) visibleToBank(user, event)
                else event.companyId == user.companyId && event.applicationId in allowed
            if (visible && !send(id, subscriber, event)) break
            subscriber.cursor = event.id
        }
    }

    private fun active(id: UUID, subscriber: Subscriber): Boolean {
        if (Instant.now().isBefore(subscriber.expiresAt)) return subscribers.containsKey(id)
        subscribers.remove(id)
        subscriber.emitter.complete()
        return false
    }

    @Scheduled(fixedDelay = 15_000)
    fun heartbeat() {
        subscribers.forEach { (id, s) ->
            if (!s.initialized) return@forEach
            if (!active(id, s)) return@forEach
            try {
                s.emitter.send(SseEmitter.event().comment("ping"))
            } catch (e: Exception) {
                subscribers.remove(id)
            }
        }
    }

    private companion object { const val BATCH_SIZE = 500 }

    val subscriberCount: Int get() = subscribers.size

    private fun visibleToBank(user: CurrentUser, event: ApplicationEvent): Boolean {
        val app = applications.findById(event.applicationId) ?: return false
        val hasDossier = when (user.role) {
            Role.UNDERWRITER -> app.assigneeId == user.id ||
                (app.assigneeId == null && app.status == ApplicationStatus.MANUAL_REVIEW)
            Role.HEAD -> documentPermissions.inHeadPortfolio(app.companyId, user.id)
            Role.CLIENT, Role.SALES_AGENT -> false
        }
        if (!hasDossier) return false
        if (event.type in setOf("DOCUMENT_UPLOADED", "DOCUMENT_REMOVED", "DOCUMENT_RECOGNIZED")) {
            return when (user.role) {
                Role.UNDERWRITER -> documentPermissions.canReadApplication(app.id, user.id)
                Role.HEAD -> documentPermissions.canReadCompany(app.companyId, user.id)
                Role.CLIENT, Role.SALES_AGENT -> false
            }
        }
        return true
    }

    private fun send(id: UUID, s: Subscriber, e: ApplicationEvent): Boolean {
        try {
            val payload = StreamEvent(e.id, e.applicationId, e.type, e.toStatus?.name, e.createdAt.toString())
            s.emitter.send(SseEmitter.event().id(e.id.toString()).name("application-event").data(json.write(payload), MediaType.APPLICATION_JSON))
            return true
        } catch (ex: Exception) {
            log.debug("Подписчик {} отключился: {}", id, ex.message)
            subscribers.remove(id)
            return false
        }
    }
}

/** Слушает канал application_events на выделенном соединении и передаёт id событий в рассылку. */
@Component
class PgEventListener(private val dataSource: DataSource, private val stream: EventStream, private val runtime: ru.smartcredit.api.runtime.RuntimeRole) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var running = false
    private var thread: Thread? = null

    override fun start() {
        if (!runtime.runs("events")) return
        running = true
        thread = Thread.ofVirtual().name("pg-event-listener").start(::loop)
    }

    /** Без прерывания потока: ожидание NOTIFY ограничено 5 с, и цикл завершится сам. */
    override fun stop() {
        running = false
    }

    override fun isRunning() = running

    private fun loop() {
        while (running) {
            try {
                dataSource.connection.use { connection ->
                    connection.createStatement().use { it.execute("LISTEN application_events") }
                    val pg = connection.unwrap(PGConnection::class.java)
                    log.info("Подписка на NOTIFY application_events активна")
                    while (running) {
                        pg.getNotifications(5_000)?.forEach { n -> n.parameter.toLongOrNull()?.let(stream::dispatch) }
                    }
                }
            } catch (e: Exception) {
                if (!running || Thread.currentThread().isInterrupted) return
                log.warn("Соединение LISTEN потеряно, переподключаемся: {}", e.message)
                runCatching { Thread.sleep(2_000) }
            }
        }
    }
}

@RestController
@RequestMapping("/api/v1/events")
@Tag(name = "events", description = "Поток событий (SSE): изменения заявок в реальном времени")
class EventsController(private val stream: EventStream) {

    @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    @Operation(summary = "Подписка на события. Last-Event-ID — дочитать пропущенное после обрыва")
    fun stream(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestHeader(name = "Last-Event-ID", required = false) lastEventId: String?,
    ): SseEmitter = stream.subscribe(CurrentUser.from(jwt), lastEventId?.toLongOrNull(), jwt.expiresAt ?: Instant.now())
}
