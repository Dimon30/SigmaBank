package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

import ru.smartcredit.api.assessment.*
@Component
class AssessmentStage internal constructor(private val processing: AssessmentProcessing, private val tx: TransactionTemplate) {
    fun run(task: ConveyorTask): StageOutcome = tx.execute { processing.run(task) }
}
