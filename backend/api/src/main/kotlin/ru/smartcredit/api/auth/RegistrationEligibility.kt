package ru.smartcredit.api.auth

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.RegistryExtract
import java.util.UUID

@Service
internal class RegistrationEligibility(private val companies: CompanyRepository, private val users: UserRepository) {
    fun check(inn: String, extract: RegistryExtract) {
        if (extract.status != EntityStatus.ACTIVE) {
            throw UnprocessableException("COMPANY_NOT_ACTIVE", "По данным реестра компания не действует — подключить её к кабинету нельзя")
        }
        companies.findByInn(inn)?.let { users.requireCompanyAvailable(it.id) }
    }
}

internal fun UserRepository.requireCompanyAvailable(companyId: UUID) {
    if (countClients(companyId) > 0) throw ConflictException("COMPANY_ALREADY_REGISTERED",
        "Компания уже подключена к кабинету — войдите под учётной записью, созданной при подключении")
}
