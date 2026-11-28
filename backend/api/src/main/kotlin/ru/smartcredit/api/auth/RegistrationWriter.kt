package ru.smartcredit.api.auth

import org.springframework.dao.DuplicateKeyException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.RegistryExtract
import java.time.OffsetDateTime
import java.util.UUID

@Service
internal class RegistrationWriter(private val companies: CompanyRepository, private val users: UserRepository, private val passwords: PasswordEncoder, private val tx: TransactionTemplate) {
    fun create(prepared: PreparedRegistration): User {
        val r = prepared.request
        return create(r, prepared.extract, prepared.login, prepared.email, passwords.encode(r.password)!!, OffsetDateTime.now())
    }

    fun createApproved(r: RegistrationRequest, passwordHash: String, extract: RegistryExtract, consentAt: OffsetDateTime): User =
        create(r, extract, r.login.trim().lowercase(), r.email.trim().lowercase(), passwordHash, consentAt)

    private fun create(r: RegistrationRequest, extract: RegistryExtract, login: String, email: String, passwordHash: String, consentAt: OffsetDateTime): User {
        val inn = extract.inn
        return try {
            tx.execute {
                val companyId = companies.insertIfAbsent(UUID.randomUUID(), inn, extract.kind, null)
                companies.applyRegistry(companyId, extract)
                // UPDATE компании удерживает её строку до commit. Параллельная регистрация увидит первого клиента.
                users.requireCompanyAvailable(companyId)
                val user = User(
                    id = UUID.randomUUID(), login = login, passwordHash = passwordHash, role = Role.CLIENT,
                    fullName = fullName(r), position = r.position.trim(), companyId = companyId, demoScenario = null,
                    demoOrder = null, phone = RegistrationValidation.phone(r.phone), email = email, pdConsentAt = consentAt,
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
