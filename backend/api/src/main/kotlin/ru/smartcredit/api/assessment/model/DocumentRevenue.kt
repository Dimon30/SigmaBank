package ru.smartcredit.api.assessment.model

import java.math.BigDecimal
import java.util.UUID

/** Выручка, подтверждённая документом клиента. */
data class DocumentRevenue(
    val documentId: UUID,
    /** В годовом выражении — ею пользуется кредитная политика. */
    val amount: BigDecimal,
    /** Как указано в документе. */
    val reported: BigDecimal,
    val year: Int,
    /** Дней деятельности в отчётном году, если бизнес зарегистрирован в этом году. */
    val activeDays: Int?,
    val source: String,
)
