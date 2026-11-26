package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.config.AppProperties
import java.time.Instant
import java.util.UUID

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
class AuthProfileService(private val users: UserRepository, private val presentation: UserPresentation) {
    fun me(current: CurrentUser): UserView = presentation.view(users.findById(current.id) ?: throw NotFoundException("Пользователь не найден — войдите заново"))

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
    fun me(@AuthenticationPrincipal jwt: Jwt) = profile.me(CurrentUser.from(jwt))}
