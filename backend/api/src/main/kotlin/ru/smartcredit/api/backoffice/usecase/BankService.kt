package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.EmployeeInfoRequest
import ru.smartcredit.api.backoffice.QueueGroup
import ru.smartcredit.api.backoffice.QueueResponse
import ru.smartcredit.api.backoffice.query.BankQueryService
import java.math.BigDecimal
import java.util.UUID

/** Фасад рабочего места банка: команды и возвращаемое досье объединены транзакцией сценария. */
@Service
class BankService(
    private val queries: BankQueryService,
    private val decisions: BankDecisionService,
) {
    fun queue(group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser): QueueResponse =
        queries.queue(group, mine, query, user)

    fun dossier(user: CurrentUser, id: UUID): Dossier = queries.dossier(user, id)

    @Transactional
    fun assign(user: CurrentUser, id: UUID): Dossier {
        decisions.assign(user, id)
        return queries.dossier(user, id)
    }

    @Transactional
    fun decide(user: CurrentUser, id: UUID, r: EmployeeDecisionRequest, idempotencyKey: String): Dossier {
        decisions.decide(user, id, r, idempotencyKey)
        return queries.dossier(user, id)
    }

    @Transactional
    fun requestInfo(user: CurrentUser, id: UUID, r: EmployeeInfoRequest): Dossier {
        decisions.requestInfo(user, id, r)
        return queries.dossier(user, id)
    }

    companion object {
        /** Лимит решения кредитного аналитика; выше — только руководитель. */
        val ANALYST_LIMIT: BigDecimal = BankDecisionService.ANALYST_LIMIT
    }
}
