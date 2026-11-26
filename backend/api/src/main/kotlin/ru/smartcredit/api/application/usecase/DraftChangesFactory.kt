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
internal class DraftChangesFactory(private val productService: ProductService, private val json: Jsonb) {
    fun changes(app: Application, r: UpdateDraftRequest): DraftChanges {
        val productId = r.productCode?.let { productService.find(it).id } ?: app.productId
        val form = json.patch(app.form, r.form)
        return DraftChanges(
            productId = productId,
            amount = if (r.clearAmount) null else r.amount?.also(::requirePositive) ?: app.amount,
            termMonths = r.termMonths?.also(::requirePositiveTerm) ?: app.termMonths,
            purpose = r.purpose ?: app.purpose,
            purposeDescription = r.purposeDescription?.take(MAX_TEXT) ?: app.purposeDescription,
            form = form,
            bkiConsentAt = consentTimestamp(r.bkiConsent, app.bkiConsentAt),
        )
    }
    /** Отсутствие поля сохраняет согласие; false отзывает его, повторное true сохраняет исходное время. */
    private fun consentTimestamp(requested: Boolean?, previous: OffsetDateTime?): OffsetDateTime? = when (requested) {
        true -> previous ?: OffsetDateTime.now()
        false -> null
        null -> previous
    }

    private fun requirePositive(amount: BigDecimal) {
        if (amount <= BigDecimal.ZERO) throw BadRequestException("BAD_AMOUNT", "Сумма должна быть больше нуля")
    }

    private fun requirePositiveTerm(term: Int) {
        if (term !in 1..120) throw BadRequestException("BAD_TERM", "Срок — от 1 до 120 месяцев")
    }

    companion object { private const val MAX_TEXT = 2000 }
}
