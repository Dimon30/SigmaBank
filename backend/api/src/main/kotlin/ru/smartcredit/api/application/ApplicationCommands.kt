package ru.smartcredit.api.application

import ru.smartcredit.api.product.Purpose
import tools.jackson.databind.JsonNode
import java.math.BigDecimal

data class CreateDraftRequest(
    val productCode: String? = null,
    val amount: BigDecimal? = null,
    val termMonths: Int? = null,
    val purpose: Purpose? = null,
    val purposeDescription: String? = null,
)

/** Автосохранение: передаются только изменённые поля; form сливается с сохранённой. */
data class UpdateDraftRequest(
    val productCode: String? = null,
    val amount: BigDecimal? = null,
    val clearAmount: Boolean = false,
    val termMonths: Int? = null,
    val purpose: Purpose? = null,
    val purposeDescription: String? = null,
    val form: JsonNode? = null,
    val bkiConsent: Boolean? = null,
)

data class InfoResponseRequest(val answer: String)

data class SignRequest(val password: String)

