package ru.smartcredit.api.salesagent

import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import org.springframework.http.HttpStatus
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

enum class SalesPhase { EDITING, REVIEW }

data class SalesCard(
    val id: UUID,
    val number: String,
    val companyName: String,
    val status: ApplicationStatus,
    val statusTitle: String,
    val phase: SalesPhase,
    val version: Long,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purposeDescription: String?,
    val comment: String?,
    val expiresAt: OffsetDateTime,
    val nextStep: String,
) {
    val canEdit: Boolean get() = status == ApplicationStatus.DRAFT && phase == SalesPhase.EDITING
}

data class ClientGrant(
    val agentName: String,
    val agentLogin: String,
    val phase: SalesPhase,
    val comment: String?,
    val expiresAt: OffsetDateTime,
)

data class ClientSalesAccess(val grant: ClientGrant?, val version: Long)
data class SalesDraftPatch(val version: Long, val amount: BigDecimal? = null, val termMonths: Int? = null,
    val purposeDescription: String? = null)
data class GrantAgentRequest(val login: String)
data class HandoffRequest(val version: Long)
data class ReturnDraftRequest(val version: Long, val comment: String)

internal fun CurrentUser.requireRole(required: Role) {
    if (role != required) throw ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Действие недоступно для этой роли")
}

internal fun checkVersion(current: Long, expected: Long?) {
    if (current != expected) throw ConflictException("VERSION_CONFLICT", "Обновите заявку и проверьте актуальную версию")
}
