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
internal class RegistrationEligibility(private val companies: CompanyRepository, private val users: UserRepository) {
    fun check(inn: String, extract: RegistryExtract) {
        if (extract.status != EntityStatus.ACTIVE) {
            throw UnprocessableException("COMPANY_NOT_ACTIVE", "По данным реестра компания не действует — подключить её к кабинету нельзя")
        }
        companies.findByInn(inn)?.let {
            if (users.countClients(it.id) > 0) {
                throw ConflictException("COMPANY_ALREADY_REGISTERED",
                    "Компания уже подключена к кабинету — войдите под учётной записью, созданной при подключении")
            }
        }
    }
}
