package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application

@Component
class ApplicationDetailsQuery(private val presentation: ApplicationPresentationQuery) {
    fun read(app: Application): ApplicationDetails {
        val display = presentation.read(app)
        return ApplicationDetails(
            ApplicationIdentity(app.id, app.number, app.status, app.status.title),
            ApplicationFormView(app.amount, app.termMonths, app.purposeDescription, display.form, app.bkiConsentAt != null),
            ApplicationLifecycle(display.stage, display.progress, display.canEdit, display.canCancel,
                app.version, app.createdAt, app.updatedAt, app.submittedAt),
        )
    }
}
