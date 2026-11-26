package ru.smartcredit.api.application.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@Component
internal class SubmissionAccess(private val access: ApplicationAccess) {
    fun load(user: CurrentUser, id: UUID, target: ApplicationStatus): Application {
        val app = access.load(user, id)
        Transitions.check(app.status, target, ActorType.CLIENT)
        return app
    }
}
