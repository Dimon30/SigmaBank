package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.CreateDraftRequest
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@Component
internal class DraftCreationCommand(private val applications: ApplicationRepository, private val factory: DraftCreationFactory, private val events: DraftCreatedEvents) {
    fun createDraft(user: CurrentUser, request: CreateDraftRequest): UUID {
        val prepared = factory.create(user, request, applications.nextNumber())
        val app = prepared.application
        applications.insert(app)
        events.created(app, user, prepared.productCode)
        return app.id
    }
}
