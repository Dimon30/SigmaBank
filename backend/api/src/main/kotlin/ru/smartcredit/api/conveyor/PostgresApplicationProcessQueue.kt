package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ApplicationProcessQueue
import java.util.UUID

/** Сохраняет задачу в PostgreSQL, используя транзакцию вызывающего сценария. */
@Component
class PostgresApplicationProcessQueue(
    private val tasks: TaskRepository,
    private val props: ConveyorProperties,
) : ApplicationProcessQueue {
    override fun enqueueCheck(applicationId: UUID) = tasks.enqueue(applicationId, Stage.CHECK, props.stageDelay)

    override fun enqueueDisbursement(applicationId: UUID) = tasks.enqueue(applicationId, Stage.DISBURSE, props.stageDelay)
}
