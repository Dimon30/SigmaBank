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
internal class RegistrationWriter(private val companies: CompanyRepository, private val users: UserRepository, private val passwords: PasswordEncoder, private val tx: TransactionTemplate) {
    fun create(prepared: PreparedRegistration): User {
        val r = prepared.request
        val extract = prepared.extract
        val inn = extract.inn
        val login = prepared.login
        val email = prepared.email
        return try {
            tx.execute {
                val companyId = companies.insertIfAbsent(UUID.randomUUID(), inn, extract.kind, null)
                companies.applyRegistry(companyId, extract)
                val user = User(
                    id = UUID.randomUUID(), login = login, passwordHash = passwords.encode(r.password)!!, role = Role.CLIENT,
                    fullName = fullName(r), position = r.position.trim(), companyId = companyId, demoScenario = null,
                    demoOrder = null, phone = RegistrationValidation.phone(r.phone), email = email, pdConsentAt = OffsetDateTime.now(),
                )
                if (!users.insert(user)) throw ConflictException("LOGIN_TAKEN", "Логин занят — придумайте другой")
                user
            }!!
        } catch (e: DuplicateKeyException) {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется")
        }
    }
    private fun fullName(r: RegistrationRequest) =
        listOfNotNull(r.lastName, r.firstName, r.middleName?.takeIf { it.isNotBlank() })
            .joinToString(" ") { part -> part.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.lowercase().replaceFirstChar(Char::titlecase) } }

}
