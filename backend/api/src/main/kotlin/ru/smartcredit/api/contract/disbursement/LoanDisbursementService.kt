package ru.smartcredit.api.contract.disbursement

import java.time.LocalDate
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.contract.ContractClients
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
