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
internal class DraftCreatedEvents(private val events: EventRepository) {
    fun created(app: Application, user: CurrentUser, productCode: String?) {
        events.append(app, EventTypes.DRAFT_CREATED, ActorType.CLIENT, user.id, user.name, to = ApplicationStatus.DRAFT,
            payload = mapOf("product" to productCode, "amount" to app.amount, "termMonths" to app.termMonths))
    }
}
