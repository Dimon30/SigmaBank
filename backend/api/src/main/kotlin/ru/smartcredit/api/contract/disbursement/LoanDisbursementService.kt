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

@Service
class LoanDisbursementService internal constructor(private val terms: DisbursementTermsQuery,
    private val clients: ContractClients, private val writer: DisbursementWriter) {
    fun disburse(app: Application) {
        val request = terms.read(app)
        val result = clients.disburse(request.number, request.inn, request.amount, request.months)
        val schedule = LoanMath.schedule(request.amount, request.rate, request.months, LocalDate.now())
        writer.commit(request.applicationId, result, schedule)
    }
}
