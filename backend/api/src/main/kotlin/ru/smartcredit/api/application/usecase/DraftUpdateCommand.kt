package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.DraftChanges
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.ProductService
import java.math.BigDecimal
import java.time.OffsetDateTime
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@Component
internal class DraftUpdateCommand(private val applications: ApplicationRepository, private val access: ApplicationAccess, private val factory: DraftChangesFactory) {
    fun updateDraft(user: CurrentUser, id: UUID, expectedVersion: Long, r: UpdateDraftRequest) {
        val app = access.load(user, id)
        if (app.status != ApplicationStatus.DRAFT) {
            throw ConflictException("NOT_EDITABLE", "Заявка уже отправлена — изменить её нельзя")
        }
        val changes = factory.changes(app, r)
        if (!applications.updateDraft(id, expectedVersion, changes)) {
            throw ConflictException("VERSION_CONFLICT", "Заявку изменили в другой вкладке — обновите страницу",
                mapOf("currentVersion" to applications.findById(id)?.version))
        }
    }

}
