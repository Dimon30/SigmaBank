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

/** Регистрация представителя компании в кабинете. Поля проверяются на сервере, ошибки — по каждому полю. */
data class RegistrationRequest(
    val inn: String = "",
    val lastName: String = "",
    val firstName: String = "",
    val middleName: String? = null,
    val position: String = "",
    val phone: String = "",
    val email: String = "",
    val login: String = "",
    val password: String = "",
    /** Согласие на обработку персональных данных (152-ФЗ). */
    val personalDataConsent: Boolean = false,
    /** Подтверждение, что пользователь вправе представлять компанию. */
    val authorityConfirmed: Boolean = false,
)

/** Компания по ИНН — для подтверждения перед регистрацией. */
data class RegistrationCompany(
    val inn: String,
    val kind: EntityKind,
    val kindTitle: String,
    val name: String,
    val ogrn: String,
    val kpp: String?,
    val registeredAt: LocalDate,
    val active: Boolean,
    val statusTitle: String,
    val address: String?,
    val headName: String?,
    val headTitle: String?,
    val mainActivity: String?,
    /** Компания уже подключена к кабинету — нужно войти, а не регистрироваться. */
    val alreadyRegistered: Boolean,
    /** Должности на выбор: у ИП — сам предприниматель или его сотрудник. */
    val positions: List<String>,
)

@Service
class RegistrationService(
    private val users: UserRepository,
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
    private val passwords: PasswordEncoder,
    private val auth: AuthService,
    private val tx: TransactionTemplate,
) {

    fun lookup(rawInn: String): RegistrationCompany {
        val inn = rawInn.filter(Char::isDigit)
        RegistrationValidation.innProblem(inn)?.let { throw ApiException(HttpStatus.BAD_REQUEST, "BAD_INN", it, listOf(FieldProblem("inn", it))) }
        val extract = extract(inn)
        val registered = companies.findByInn(inn)?.let { users.countClients(it.id) > 0 } ?: false
        return view(extract, registered)
    }

    fun register(r: RegistrationRequest): TokenResponse {
        val problems = RegistrationValidation.validate(r)
        if (problems.isNotEmpty()) throw ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте заполнение полей", problems)
        val inn = r.inn.filter(Char::isDigit)
        val extract = extract(inn)
        if (extract.status != EntityStatus.ACTIVE) {
            throw UnprocessableException("COMPANY_NOT_ACTIVE", "По данным реестра компания не действует — подключить её к кабинету нельзя")
        }
        companies.findByInn(inn)?.let {
            if (users.countClients(it.id) > 0) {
                throw ConflictException("COMPANY_ALREADY_REGISTERED",
                    "Компания уже подключена к кабинету — войдите под учётной записью, созданной при подключении")
            }
        }
        val login = r.login.trim().lowercase()
        val email = r.email.trim().lowercase()
        if (users.findByLogin(login) != null) {
            throw ConflictException("LOGIN_TAKEN", "Логин занят — придумайте другой", listOf(FieldProblem("login", "Логин занят")))
        }
        if (users.findByEmail(email) != null) {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется", listOf(FieldProblem("email", "Email уже используется")))
        }

        val user = try {
            tx.execute {
                val companyId = companies.insertIfAbsent(UUID.randomUUID(), inn, extract.kind, null)
                companies.applyRegistry(companyId, extract)
                val user = User(
                    id = UUID.randomUUID(), login = login, passwordHash = passwords.encode(r.password)!!, role = Role.CLIENT,
                    fullName = fullName(r), position = r.position.trim(), companyId = companyId, demoScenario = null,
                    demoOrder = null, phone = phone(r.phone), email = email, pdConsentAt = OffsetDateTime.now(),
                )
                if (!users.insert(user)) throw ConflictException("LOGIN_TAKEN", "Логин занят — придумайте другой")
                user
            }!!
        } catch (e: DuplicateKeyException) {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется")
        }
        return auth.issue(user)
    }

    private fun extract(inn: String): RegistryExtract = try {
        registry.extract(inn)
    } catch (e: SourceUnavailableException) {
        throw ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRY_UNAVAILABLE", "Реестр ЕГРЮЛ/ЕГРИП сейчас недоступен — попробуйте через минуту")
    } catch (e: SourceDataException) {
        throw UnprocessableException("REGISTRY_ERROR", "Компания с таким ИНН в реестре не найдена")
    }

    private fun view(e: RegistryExtract, registered: Boolean) = RegistrationCompany(
        inn = e.inn,
        kind = e.kind,
        kindTitle = if (e.kind == EntityKind.UL) "Юридическое лицо" else "Индивидуальный предприниматель",
        name = e.shortName ?: e.fullName,
        ogrn = e.ogrn,
        kpp = e.kpp,
        registeredAt = e.registeredAt,
        active = e.status == EntityStatus.ACTIVE,
        statusTitle = when (e.status) {
            EntityStatus.ACTIVE -> "Действующая"
            EntityStatus.LIQUIDATING -> "В процессе ликвидации"
            EntityStatus.TERMINATED -> "Прекратила деятельность"
        },
        address = listOfNotNull(e.regionName, e.locality?.let { "г. $it" }).joinToString(", ").ifEmpty { null },
        headName = e.head?.full,
        headTitle = e.headTitle,
        mainActivity = e.mainActivity?.let { "${it.code} — ${it.name}" },
        alreadyRegistered = registered,
        positions = if (e.kind == EntityKind.IP) IP_POSITIONS else UL_POSITIONS,
    )

    private fun fullName(r: RegistrationRequest) =
        listOfNotNull(r.lastName, r.firstName, r.middleName?.takeIf { it.isNotBlank() })
            .joinToString(" ") { part -> part.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.lowercase().replaceFirstChar(Char::titlecase) } }

    companion object {
        private val UL_POSITIONS = listOf("Генеральный директор", "Главный бухгалтер", "Финансовый директор", "Сотрудник по доверенности")
        private val IP_POSITIONS = listOf("Индивидуальный предприниматель", "Бухгалтер", "Сотрудник по доверенности")

        /** Нормализованный российский мобильный номер; совместимый вход для вызывающего кода. */
        fun phone(raw: String): String? = RegistrationValidation.phone(raw)
    }
}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth", description = "Вход и профиль пользователя")
class RegistrationController(private val registration: RegistrationService) {

    @GetMapping("/registration/company")
    @Operation(summary = "Компания по ИНН из ЕГРЮЛ/ЕГРИП — для подтверждения перед регистрацией", security = [])
    fun company(@RequestParam inn: String) = registration.lookup(inn)

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Регистрация представителя компании: сведения о компании подтягиваются из ЕГРЮЛ/ЕГРИП, сразу выдаётся токен", security = [])
    fun register(@RequestBody request: RegistrationRequest) = registration.register(request)
}
