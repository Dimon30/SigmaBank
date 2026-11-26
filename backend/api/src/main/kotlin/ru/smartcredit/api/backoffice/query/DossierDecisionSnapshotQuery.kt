package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.StoredDecision
import ru.smartcredit.api.auth.UserRepository
import java.util.UUID

data class DossierDecisionSnapshot(val decisions: List<StoredDecision>, val employeeNames: Map<UUID, String?>)

@Component
class DossierDecisionSnapshotQuery(private val assessments: CreditDecisionRepository, private val users: UserRepository) {
    fun read(id: UUID): DossierDecisionSnapshot {
        val decisions = assessments.decisions(id)
        val names = decisions.mapNotNull { it.employeeId }.distinct().associateWith { users.findById(it)?.fullName }
        return DossierDecisionSnapshot(decisions, names)
    }
}
