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

/** Выдача подписанного кредита: вызов АБС и атомарная запись графика, счетов и статуса. */
@Service
class LoanDisbursementService(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val assessments: CreditDecisionRepository,
    private val contracts: ContractRepository,
    private val clients: ContractClients,
    private val companies: CompanyRepository,
    private val tx: TransactionTemplate,
) {
    /** Этап конвейера DISBURSE: выдача в АБС, график платежей, статус «Кредит выдан». */
    fun disburse(app: Application) {
        val contract = contracts.findByApplication(app.id) ?: throw IllegalStateException("Нет договора для выдачи")
        val offer = assessments.latestOffer(app.id)!!
        val company = companies.findById(app.companyId)!!
        val result = clients.disburse(contract.number, company.inn, offer.amount, offer.termMonths)
        val schedule = LoanMath.schedule(offer.amount, offer.rate, offer.termMonths, LocalDate.now())
        tx.executeWithoutResult {
            val fresh = applications.findById(app.id)!!
            if (fresh.status != ApplicationStatus.SIGNED) return@executeWithoutResult
            contracts.markDisbursed(app.id, result, schedule)
            transitions.transition(fresh, ApplicationStatus.ISSUED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "${MoneyFormat.rub(result.amount)} зачислены на расчётный счёт ${result.settlementAccount}",
                    "loanAccount" to result.loanAccount))
        }
    }
}
