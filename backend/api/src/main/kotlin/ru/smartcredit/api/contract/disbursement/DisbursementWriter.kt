package ru.smartcredit.api.contract.disbursement

import java.time.LocalDate
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.contract.ContractClients
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.product.LoanMath

import java.util.UUID
import ru.smartcredit.api.contract.DisbursementData
import ru.smartcredit.api.product.ScheduleRow

@Service
internal class DisbursementWriter(private val applications: ApplicationRepository,
    private val contracts: ContractRepository, private val transitions: ApplicationTransitions,
    private val tx: TransactionTemplate) {
    fun commit(id: UUID, result: DisbursementData, schedule: List<ScheduleRow>) {
        tx.executeWithoutResult {
            val fresh = applications.findById(id)!!
            if (fresh.status != ApplicationStatus.SIGNED) return@executeWithoutResult
            contracts.markDisbursed(id, result, schedule)
            transitions.transition(fresh, ApplicationStatus.ISSUED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "${MoneyFormat.rub(result.amount)} зачислены на расчётный счёт ${result.settlementAccount}",
                    "loanAccount" to result.loanAccount))
        }
    }
}
