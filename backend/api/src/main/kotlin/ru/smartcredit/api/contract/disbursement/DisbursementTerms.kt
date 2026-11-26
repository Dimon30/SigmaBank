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

import java.math.BigDecimal
import java.util.UUID

internal data class DisbursementTerms(val applicationId: UUID, val number: String, val inn: String,
    val amount: BigDecimal, val months: Int, val rate: BigDecimal)

@Service
internal class DisbursementTermsQuery(private val contracts: ContractRepository,
    private val assessments: CreditDecisionRepository, private val companies: CompanyRepository) {
    fun read(app: Application): DisbursementTerms {
        val contract = contracts.findByApplication(app.id) ?: throw IllegalStateException("Нет договора для выдачи")
        val offer = assessments.latestOffer(app.id)!!
        val company = companies.findById(app.companyId)!!
        return DisbursementTerms(app.id, contract.number, company.inn, offer.amount, offer.termMonths, offer.rate)
    }
}
