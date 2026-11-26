package ru.smartcredit.api.conveyor

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/** Передача специалисту после исчерпания технических повторов этапа. */
@Component
class ConveyorFailureHandler internal constructor(private val access: FailedConveyorAccess,
    private val decisions: TechnicalDecisionWriter, private val transitions: TechnicalReviewTransition,
    private val tx: TransactionTemplate) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun escalate(task: ConveyorTask, reason: String) = tx.executeWithoutResult {
        val app = access.load(task) ?: return@executeWithoutResult
        transitions.apply(app, decisions.save(app.id, reason))
        log.warn("Заявка {} передана специалисту после сбоев этапа {}", app.id, task.stage)
    }
}
