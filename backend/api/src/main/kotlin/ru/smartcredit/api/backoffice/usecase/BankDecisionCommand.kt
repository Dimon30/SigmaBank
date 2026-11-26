package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.common.Idempotency
import java.util.UUID

/** Все записи участвуют в транзакции BankService; факты условий читаются одним снимком. */
@Component
internal class BankDecisionCommand(private val idempotency: Idempotency, private val context: EmployeeDecisionContextQuery,
    private val terms: EmployeeOfferPreparationQuery, private val writer: EmployeeDecisionWriter,
    private val transition: EmployeeDecisionTransition) {
    fun decide(user: CurrentUser, id: UUID, request: EmployeeDecisionRequest, idempotencyKey: String) {
        if (!idempotency.claim(user.id, idempotencyKey, "decide:$id")) return
        val context = context.read(user, id, request)
        val decision = writer.write(context, terms.read(context))
        transition.apply(context, decision)
    }
}
