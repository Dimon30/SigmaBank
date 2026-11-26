package ru.smartcredit.api.auth

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ApiException

@Service
internal class RegistrationPreparation(private val registry: RegistrationRegistry, private val eligibility: RegistrationEligibility, private val credentials: RegistrationCredentials) {
    fun prepare(r: RegistrationRequest): PreparedRegistration {
        val problems = RegistrationValidation.validate(r)
        if (problems.isNotEmpty()) throw ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте заполнение полей", problems)
        val inn = r.inn.filter(Char::isDigit)
        val extract = registry.extract(inn)
        eligibility.check(inn, extract)
        val login = r.login.trim().lowercase()
        val email = r.email.trim().lowercase()
        credentials.check(login, email)
        return PreparedRegistration(r, extract, login, email)
    }
}
