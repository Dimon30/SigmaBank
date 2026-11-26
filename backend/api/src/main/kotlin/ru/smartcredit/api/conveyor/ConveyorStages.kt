package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Service

/** Диспетчер этапов: каждый обработчик владеет своими зависимостями и границами транзакции. */
@Service
class ConveyorStages(
    private val checking: CheckingStage,
    private val enrichment: EnrichmentStage,
    private val assessment: AssessmentStage,
    private val disbursement: DisbursementStage,
) {
    fun run(task: ConveyorTask): StageOutcome = when (task.stage) {
        Stage.CHECK -> checking.run(task)
        Stage.ENRICH -> enrichment.run(task)
        Stage.ASSESS -> assessment.run(task)
        Stage.DISBURSE -> disbursement.run(task)
    }
}
