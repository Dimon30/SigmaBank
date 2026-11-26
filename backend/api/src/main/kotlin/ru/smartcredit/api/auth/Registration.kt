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
class RegistrationService internal constructor(private val preparation: RegistrationPreparation,
    private val writer: RegistrationWriter, private val auth: AuthService) {
    fun register(r: RegistrationRequest): TokenResponse = auth.issue(writer.create(preparation.prepare(r)))
}
