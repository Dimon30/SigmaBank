package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ClientDraftCreation
import ru.smartcredit.api.application.CreateDraftRequest
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser

@Component
internal class DraftCreationCommand(private val applications: ApplicationRepository, private val factory: DraftCreationFactory, private val events: DraftCreatedEvents) : ClientDraftCreation {
    override fun createDraft(user: CurrentUser, request: CreateDraftRequest): Application {
        val prepared = factory.create(user, request, applications.nextNumber())
        val app = prepared.application
        applications.insert(app)
        events.created(app, user, prepared.productCode)
        return app
    }
}
