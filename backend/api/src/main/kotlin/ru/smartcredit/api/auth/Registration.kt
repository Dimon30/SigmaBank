package ru.smartcredit.api.auth

import org.springframework.stereotype.Service
import ru.smartcredit.fns.EntityKind
import java.time.LocalDate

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
