package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.dao.DuplicateKeyException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.config.AppProperties

@Service
class DemoAuthService(private val users: UserRepository, private val presentation: UserPresentation,
    private val props: AppProperties, private val auth: AuthService) {
    fun demoLogin(login: String): TokenResponse {
        if (!props.demoMode) throw ApiException(HttpStatus.FORBIDDEN, "DEMO_DISABLED", "Демо-вход выключен")
        val user = users.findByLogin(login)?.takeIf { it.demoOrder != null } ?: throw NotFoundException("Демо-пользователь не найден")
        return auth.issue(user)
    }

    fun demoAccounts(): List<DemoAccount> {
        if (!props.demoMode) return emptyList()
        return users.findDemoAccounts().map {
            DemoAccount(it.login, it.role, it.fullName, it.position, presentation.companyName(it.companyId), it.demoScenario)
        }
    }

}

@Service
class AuthProfileService(private val users: UserRepository, private val presentation: UserPresentation, private val auth: AuthService) {
    fun me(current: CurrentUser): UserView = presentation.view(users.findById(current.id) ?: throw NotFoundException("Пользователь не найден — войдите заново"))

    fun update(current: CurrentUser, request: ProfileUpdateRequest): TokenResponse {
        if (current.role != Role.CLIENT) throw ApiException(HttpStatus.FORBIDDEN, "PROFILE_EDIT_FORBIDDEN", "Редактировать профиль можно только в кабинете клиента")
        val fullName = request.fullName.trim().split(Regex("\\s+")).joinToString(" ")
        val position = request.position.trim().ifEmpty { null }
        val phone = RegistrationValidation.phone(request.phone)
        val email = request.email.trim().lowercase()
        val problems = buildList {
            if (fullName.length !in 2..150 || !PROFILE_NAME.matches(fullName)) add(FieldProblem("fullName", "Проверьте фамилию, имя и отчество"))
            if (position != null && position.length > 100) add(FieldProblem("position", "Не длиннее 100 символов"))
            if (phone == null) add(FieldProblem("phone", "Мобильный номер: +7 9XX XXX-XX-XX"))
            if (!PROFILE_EMAIL.matches(email) || email.length > 254) add(FieldProblem("email", "Проверьте email"))
        }
        if (problems.isNotEmpty()) throw ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте данные профиля", problems)
        users.findByEmail(email)?.takeIf { it.id != current.id }?.let {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется", listOf(FieldProblem("email", "Email уже используется")))
        }
        val updated = try {
            users.updateProfile(current.id, fullName, position, phone!!, email)
                ?: throw NotFoundException("Пользователь не найден — войдите заново")
        } catch (_: DuplicateKeyException) {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется", listOf(FieldProblem("email", "Email уже используется")))
        }
        return auth.issue(updated)
    }

    companion object {
        private val PROFILE_NAME = Regex("^[А-ЯЁа-яёA-Za-z][А-ЯЁа-яёA-Za-z' -]{1,149}$")
        private val PROFILE_EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }

}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class DemoAuthController(private val demo: DemoAuthService) {
    @PostMapping("/demo-login")
    @Operation(summary = "Вход демо-персоны в один клик (только в демо-режиме)", security = [])
    fun demoLogin(@Valid @RequestBody request: DemoLoginRequest) = demo.demoLogin(request.login)

    @GetMapping("/demo-accounts")
    @Operation(summary = "Демо-персоны и сотрудники для панели быстрого входа (только в демо-режиме)", security = [])
    fun demoAccounts() = demo.demoAccounts()

}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class AuthProfileController(private val profile: AuthProfileService) {
    @GetMapping("/me")
    @Operation(summary = "Текущий пользователь")
    fun me(@AuthenticationPrincipal jwt: Jwt) = profile.me(CurrentUser.from(jwt))

    @PutMapping("/profile")
    @Operation(summary = "Обновить контактные данные и ФИО текущего пользователя")
    fun update(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ProfileUpdateRequest) =
        profile.update(CurrentUser.from(jwt), request)
}

data class ProfileUpdateRequest(val fullName: String = "", val position: String = "", val phone: String = "", val email: String = "")
