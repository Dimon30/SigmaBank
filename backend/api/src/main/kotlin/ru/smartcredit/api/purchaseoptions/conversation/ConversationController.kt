package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsMode
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/purchase-options/conversation")
class ConversationController internal constructor(private val turns: ConversationTransactions, private val advisor: PurchaseOptionAdvisor,
    private val intent: PurchaseIntentModel) {
    @GetMapping
    fun history(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = turns.read(CurrentUser.from(jwt), id)

    @PostMapping
    fun ask(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody command: ConversationRequest): ConversationView {
        val user = CurrentUser.from(jwt)
        val request = command.copy(text = command.text.trim())
        if (request.text.length !in 1..1000 || request.version < 0) {
            throw BadRequestException("INVALID_MESSAGE", "Сообщение должно содержать от 1 до 1000 символов.")
        }
        val context = turns.prepare(user, id, request)
        if (context.replay) return turns.read(user, id)
        val options = context.purchase
        val items = options.options.flatMap { it.items }
        val planned = requireNotNull(options.plannedOwnRub)
        val budget = if (options.mode == PurchaseOptionsMode.SELF_FUNDED) context.priorities.maxOwnRub ?: planned else planned
        val fallback = PurchasePreferenceReader.read(context.priorities, request.text, items, budget)
        val adjustable = items.distinctBy { it.sku }.filter { item ->
            options.options.map { option -> option.items.firstOrNull { it.sku == item.sku }?.quantity ?: 0 }.distinct().size > 1
        }
        val priorities = intent.interpret(request.text, user.name, adjustable, context.recent, context.priorities, fallback)
        // Model calls are outside both database transactions; all material facts and rights are rechecked in append.
        val ranked = advisor.recommend(options, priorities)
        val turn = TurnBody(ConversationKey(user.requireCompany(), id), request.version + 1, request.requestId, user.id,
            requireNotNull(options.termsRevision), user.name, request.text, advisor.reply(ranked), priorities)
        return turns.append(user, id, request, turn)
    }
}
