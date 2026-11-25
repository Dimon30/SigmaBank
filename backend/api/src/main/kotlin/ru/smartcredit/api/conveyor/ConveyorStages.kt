package ru.smartcredit.api.conveyor

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationService
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason

/** Диспетчер этапов: каждый обработчик владеет своими зависимостями и границами транзакции. */
@Service
class ConveyorStages(
    private val checking: CheckingStage,
    private val enrichment: EnrichmentStage,
    private val assessment: AssessmentStage,
    private val disbursement: DisbursementStage,
    private val applications: ApplicationRepository,
    private val applicationService: ApplicationService,
    private val assessments: AssessmentRepository,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(task: ConveyorTask): StageOutcome = when (task.stage) {
        Stage.CHECK -> checking.run(task)
        Stage.ENRICH -> enrichment.run(task)
        Stage.ASSESS -> assessment.run(task)
        Stage.DISBURSE -> disbursement.run(task)
    }

    /** Если этап раз за разом падает по технической причине — заявку разбирает специалист, клиент не «висит». */
    fun escalate(task: ConveyorTask, reason: String) = inTx {
        val app = load(task)
        if (!Transitions.allowed(app.status, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM)) return@inTx
        val decision = PolicyDecision(Outcome.MANUAL_REVIEW,
            listOf(Reason("TECHNICAL", "Техническая ошибка конвейера: $reason", "Заявку рассмотрит специалист банка")),
            "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.", null, null, null, emptyMap())
        val id = assessments.saveDecision(app.id, decision, "SYSTEM", null, null)
        applicationService.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to id, "message" to decision.clientMessage))
        log.warn("Заявка {} передана специалисту после сбоев этапа {}", app.id, task.stage)
    }

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")

    private fun <T> inTx(block: () -> T): T = tx.execute { block() }
}
