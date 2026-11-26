package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.RegistryExtract
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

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
