package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.EmployeeInfoRequest
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import java.util.UUID

/** Фасад рабочего места банка: команды и возвращаемое досье объединены транзакцией сценария. */
@Service
class BankService internal constructor(
    private val queries: BankDossierQueryService,
    private val assignment: BankAssignmentCommand,
    private val decisions: BankDecisionCommand,
    private val information: BankInformationCommand,
) {
    @Transactional
    fun assign(user: CurrentUser, id: UUID, assigneeId: UUID = user.id): Dossier {
        assignment.assign(user, id, assigneeId)
        return queries.dossier(user, id)
    }

    @Transactional
    fun decide(user: CurrentUser, id: UUID, r: EmployeeDecisionRequest, idempotencyKey: String): Dossier {
        decisions.decide(user, id, r, idempotencyKey)
        return queries.dossier(user, id)
    }

    @Transactional
    fun requestInfo(user: CurrentUser, id: UUID, r: EmployeeInfoRequest): Dossier {
        information.requestInfo(user, id, r.question, r.requiredDocuments)
        return queries.dossier(user, id)
    }
}
