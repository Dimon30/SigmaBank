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
internal class DraftCreationFactory(private val productService: ProductService) {
    fun create(user: CurrentUser, request: CreateDraftRequest, number: String): PreparedDraft {
        val product = request.productCode?.let { productService.find(it) }
        val app = Application(
            id = UUID.randomUUID(),
            number = number,
            companyId = user.requireCompany(),
            applicantId = user.id,
            productId = product?.id,
            status = ApplicationStatus.DRAFT,
            amount = request.amount?.also(::requirePositive),
            termMonths = request.termMonths?.also(::requirePositiveTerm),
            purpose = request.purpose,
            purposeDescription = request.purposeDescription?.take(MAX_TEXT),
            form = "{}",
            bkiConsentAt = null, submittedAt = null, decidedAt = null, assigneeId = null, version = 0,
            createdAt = OffsetDateTime.now(), updatedAt = OffsetDateTime.now(),
        )
        return PreparedDraft(app, product?.code)
    }
    private fun requirePositive(amount: BigDecimal) {
        if (amount <= BigDecimal.ZERO) throw BadRequestException("BAD_AMOUNT", "Сумма должна быть больше нуля")
    }

    private fun requirePositiveTerm(term: Int) {
        if (term !in 1..120) throw BadRequestException("BAD_TERM", "Срок — от 1 до 120 месяцев")
    }

    companion object { private const val MAX_TEXT = 2000 }
}
