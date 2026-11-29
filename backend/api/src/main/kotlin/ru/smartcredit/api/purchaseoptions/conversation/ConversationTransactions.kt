package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsQuery
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsView
import java.util.UUID

internal data class TurnContext(val purchase: PurchaseOptionsView, val priorities: PurchasePriorities, val replay: Boolean, val recent: List<String> = emptyList())

@Service
internal class ConversationTransactions(private val query: PurchaseOptionsQuery, private val store: ConversationStore) {
    @Transactional(readOnly = true)
    fun read(user: CurrentUser, id: UUID): ConversationView {
        val raw = query.raw(user, id)
        return view(raw, ConversationKey(user.requireCompany(), id))
    }

    @Transactional(readOnly = true)
    fun prepare(user: CurrentUser, id: UUID, request: ConversationRequest): TurnContext {
        val raw = query.raw(user, id)
        val key = ConversationKey(user.requireCompany(), id)
        val recent = store.recent(key).map { it.body }
        // A concurrent identical delivery can commit between these two reads.
        if (replayed(key, user, request)) return TurnContext(raw, PurchasePriorities(), true)
        val last = recent.lastOrNull()
        checkOpen(raw, raw.termsRevision, last?.number ?: 0, request)
        return TurnContext(raw, last?.priorities ?: PurchasePriorities(), false, recent.map { it.question })
    }

    @Transactional
    fun append(user: CurrentUser, id: UUID, request: ConversationRequest, turn: TurnBody): ConversationView {
        // Lock the authority before the application, in the same order as the selection command.
        query.raw(user, id)
        val key = ConversationKey(user.requireCompany(), id)
        store.lock(key)
        val raw = query.raw(user, id)
        if (!replayed(key, user, request)) {
            checkOpen(raw, turn.revision, store.last(key)?.body?.number ?: 0, request)
            store.append(turn)
        }
        return view(raw, key)
    }

    private fun replayed(key: ConversationKey, user: CurrentUser, request: ConversationRequest): Boolean {
        val previous = store.find(key, request.requestId)?.body ?: return false
        if (previous.authorId != user.id || previous.question != request.text) {
            throw ConflictException("REQUEST_CHANGED", "Под этим номером уже сохранено другое сообщение.")
        }
        return true
    }

    private fun writable(raw: PurchaseOptionsView) = raw.available && raw.termsRevision != null

    private fun checkOpen(raw: PurchaseOptionsView, revision: String?, version: Long, request: ConversationRequest) {
        if (!writable(raw) || raw.termsRevision != revision) throw ConflictException("PURCHASE_CHANGED", "Условия заказа изменились. Обновите расчёт.")
        if (request.version != version) throw ConflictException("CONVERSATION_CHANGED", "В чате уже есть новое сообщение. Обновите историю.")
    }

    private fun view(raw: PurchaseOptionsView, key: ConversationKey): ConversationView {
        val turns = store.history(key)
        val messages = turns.flatMap { turn ->
            val body = turn.body
            val stale = body.revision != raw.termsRevision
            listOf(
                ConversationMessage("${body.requestId}:user", ConversationRole.USER, body.authorName, body.question,
                    turn.created, body.revision, stale),
                ConversationMessage("${body.requestId}:assistant", ConversationRole.ASSISTANT, "Интеллектуальный помощник", body.answer,
                    turn.created, body.revision, stale),
            )
        }
        return ConversationView(turns.lastOrNull()?.body?.number ?: 0, writable(raw), messages)
    }
}
