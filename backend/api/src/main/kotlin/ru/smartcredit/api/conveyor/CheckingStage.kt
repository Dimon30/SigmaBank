package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.application.ApplicationStatus

/** Проверка полноты заявки: запрос уточнений либо передача на обогащение в одной транзакции. */
@Component
class CheckingStage internal constructor(
    private val applications: ApplicationRepository,
    private val submissionValidator: ApplicationSubmissionValidator,
    private val progress: CheckingProgress,
    private val tx: TransactionTemplate,
    private val documents: ru.smartcredit.api.document.DocumentRepository? = null,
) {
    fun run(task: ConveyorTask): StageOutcome = tx.execute {
        var app = load(task)
        if (app.status == ApplicationStatus.SUBMITTED) {
            progress.start(app)
            app = load(task)
        }
        if (app.status != ApplicationStatus.CHECKING) return@execute StageOutcome.Done

        val pending = documents?.listByApplication(app.id).orEmpty().any { it.status in setOf(ru.smartcredit.api.document.DocumentStatus.UPLOADED,ru.smartcredit.api.document.DocumentStatus.PROCESSING) }
        if (pending && task.attempts < 120) return@execute StageOutcome.RetryLater("Ожидается распознавание документов", java.time.Duration.ofSeconds(5))
        val problems = submissionValidator.validate(app)
        if (problems.isNotEmpty()) {
            progress.incomplete(app, problems)
            return@execute StageOutcome.Done
        }
        progress.advance(app)
        StageOutcome.Done
    }

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
}
