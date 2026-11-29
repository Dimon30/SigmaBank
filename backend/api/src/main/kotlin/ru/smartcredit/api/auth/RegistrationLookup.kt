package ru.smartcredit.api.auth

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.registry.CompanyRegistry

@Service
class RegistrationLookup(private val companies: CompanyRepository, private val users: UserRepository, private val registry: CompanyRegistry) {
    fun lookup(rawInn: String): RegistrationCompany {
        val inn = rawInn.filter(Char::isDigit)
        RegistrationValidation.innProblem(inn)?.let { throw ApiException(HttpStatus.BAD_REQUEST, "BAD_INN", it, listOf(FieldProblem("inn", it))) }
        val extract = registry.extract(inn)
        val registered = companies.findByInn(inn)?.let { users.countClients(it.id) > 0 } ?: false
        return RegistrationCompanyView.view(extract, registered)
    }

}
