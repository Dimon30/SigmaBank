package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.contract.disbursement.LoanDisbursementService
import ru.smartcredit.api.integration.SourceUnavailableException

/** Выдача подписанного кредита; временная недоступность АБС возвращает задачу на повтор. */
@Component
class DisbursementStage(
    private val applications: ApplicationRepository,
    private val contracts: LoanDisbursementService,
    private val props: ConveyorProperties,
) {
    fun run(task: ConveyorTask): StageOutcome {
        val app = applications.findById(task.applicationId)
            ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        if (app.status != ApplicationStatus.SIGNED) return StageOutcome.Done
        return try {
            contracts.disburse(app)
            StageOutcome.Done
        } catch (e: SourceUnavailableException) {
            StageOutcome.RetryLater(e.message ?: "АБС недоступна", props.retryBackoff.multipliedBy(task.attempts.toLong()))
        }
    }
}
