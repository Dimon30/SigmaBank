package ru.smartcredit.api.application

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.observability.RuntimeMetrics
import java.time.Duration
import java.time.OffsetDateTime

/** Изменение статуса и история внутри транзакции вызывающего сценария; метрики — после её commit. */
@Component
class ApplicationTransitions(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val metrics: RuntimeMetrics,
    private val lease: ru.smartcredit.api.runtime.ConveyorLease? = null,
) {
    fun transition(
        app: Application, to: ApplicationStatus, actor: ActorType, user: CurrentUser?, eventType: String,
        payload: Map<String, Any?> = emptyMap(),
    ) {
        lease?.fence()
        Transitions.check(app.status, to, actor)
        if (!applications.updateStatus(app.id, app.version, to)) {
            throw ConflictException("VERSION_CONFLICT", "Заявку уже изменили — обновите страницу")
        }
        events.append(app, eventType, actor, user?.id, user?.name, app.status, to, payload)
        val now = OffsetDateTime.now()
        metrics.committed {
            metrics.duration("conveyor.status.residence", app.status.name, Duration.between(app.updatedAt, now))
            if (actor == ActorType.SYSTEM && to in setOf(ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER,
                    ApplicationStatus.REJECTED, ApplicationStatus.INFO_REQUESTED, ApplicationStatus.MANUAL_REVIEW)) {
                app.submittedAt?.let { metrics.duration("conveyor.application.total", to.name, Duration.between(it, now)) }
                metrics.automaticCycle(app.id, to.name, now)
            }
        }
    }
}
