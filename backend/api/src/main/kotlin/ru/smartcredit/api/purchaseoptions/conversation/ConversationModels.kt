package ru.smartcredit.api.purchaseoptions.conversation

import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class ConversationRequest(val requestId: UUID, val text: String, val version: Long)
data class ConversationView(val version: Long, val writable: Boolean, val messages: List<ConversationMessage>)
enum class ConversationRole { USER, ASSISTANT }
data class ConversationMessage(
    val id: String, val role: ConversationRole, val authorName: String, val text: String,
    val createdAt: OffsetDateTime, val revision: String, val stale: Boolean,
)

internal data class PurchasePriorities(
    val maxOwnRub: BigDecimal? = null,
    val required: Map<String, Int> = emptyMap(),
    val omitted: Set<String> = emptySet(),
    val keepFull: Boolean = false,
    val maxQuantities: Map<String, Int> = emptyMap(),
)

internal data class ConversationKey(val companyId: UUID, val applicationId: UUID)
internal data class TurnBody(
    val key: ConversationKey, val number: Long, val requestId: UUID, val authorId: UUID, val revision: String,
    val authorName: String, val question: String, val answer: String, val priorities: PurchasePriorities,
)
internal data class StoredTurn(val created: OffsetDateTime, val body: TurnBody)
