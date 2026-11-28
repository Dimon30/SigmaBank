package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.isApplicant
import ru.smartcredit.api.auth.CurrentUser

@Component
class ApplicationDetailsQuery(private val presentation: ApplicationPresentationQuery) {
    fun read(app: Application, user: CurrentUser): ApplicationDetails {
        val display = presentation.read(app)
        return ApplicationDetails(
            ApplicationIdentity(app.id, app.number, app.status, app.status.title),
            ApplicationFormView(app.amount, app.termMonths, app.purposeDescription, display.form, app.bkiConsentAt != null),
            ApplicationLifecycle(display.stage, display.progress, display.canEdit, display.canCancel,
                app.version, app.createdAt, app.updatedAt, app.submittedAt,
                canUseAssistant = app.status == ApplicationStatus.DRAFT && app.isApplicant(user)),
        )
    }
}
