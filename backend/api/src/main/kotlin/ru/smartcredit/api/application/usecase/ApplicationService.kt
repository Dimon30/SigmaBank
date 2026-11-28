package ru.smartcredit.api.application.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Общая транзакция команды и чтения её результата; внутренние команды не открывают отдельную транзакцию. */
@Service
class ApplicationService internal constructor(
    private val creation: DraftCreationCommand,
    private val drafts: DraftUpdateCommand,
    private val submissions: ApplicationSubmissionCommands,
    private val offers: ApplicationOfferCommands,
    private val information: ApplicationInformationCommands,
    private val queries: ApplicationQueryService,
) {
    @Transactional
    fun createDraft(user: CurrentUser, request: CreateDraftRequest): ApplicationView {
        val app = creation.createDraft(user, request)
        return queries.view(user, app.id)
    }

    @Transactional
    fun updateDraft(user: CurrentUser, id: UUID, expectedVersion: Long, r: UpdateDraftRequest): ApplicationView {
        drafts.updateDraft(user, id, expectedVersion, r)
        return queries.view(user, id)
    }

    @Transactional
    fun submit(user: CurrentUser, id: UUID, idempotencyKey: String, expectedVersion: Long? = null): ApplicationView {
        submissions.submit(user, id, idempotencyKey, expectedVersion)
        return queries.view(user, id)
    }

    @Transactional
    fun acceptOffer(user: CurrentUser, id: UUID, idempotencyKey: String): ApplicationView {
        offers.acceptOffer(user, id, idempotencyKey)
        return queries.view(user, id)
    }

    @Transactional
    fun declineOffer(user: CurrentUser, id: UUID): ApplicationView {
        offers.declineOffer(user, id)
        return queries.view(user, id)
    }

    @Transactional
    fun answerInfoRequest(user: CurrentUser, id: UUID, answer: String): ApplicationView {
        information.answerInfoRequest(user, id, answer)
        return queries.view(user, id)
    }

    @Transactional
    fun cancel(user: CurrentUser, id: UUID): ApplicationView {
        submissions.cancel(user, id)
        return queries.view(user, id)
    }
}
