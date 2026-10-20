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

data class LoginRequest(@field:NotBlank val login: String, @field:NotBlank val password: String)

data class DemoLoginRequest(@field:NotBlank val login: String)

data class UserView(
    val id: UUID,
    val login: String,
    val role: Role,
    val fullName: String,
    val position: String?,
    val companyId: UUID?,
    val companyName: String?,
)

data class TokenResponse(val accessToken: String, val expiresAt: Instant, val user: UserView)

data class DemoAccount(
    val login: String,
    val role: Role,
    val fullName: String,
    val position: String?,
    val companyName: String?,
    val scenario: String?,
)

@Service
class AuthService(
    private val users: UserRepository,
    private val companies: CompanyRepository,
    private val encoder: JwtEncoder,
    private val passwords: PasswordEncoder,
    private val props: AppProperties,
) {
    fun login(login: String, password: String): TokenResponse {
        val user = users.findByLogin(login)?.takeIf { passwords.matches(password, it.passwordHash) }
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Неверный логин или пароль")
        return issue(user)
    }

    fun demoLogin(login: String): TokenResponse {
        if (!props.demoMode) throw ApiException(HttpStatus.FORBIDDEN, "DEMO_DISABLED", "Демо-вход выключен")
        val user = users.findByLogin(login)?.takeIf { it.demoOrder != null } ?: throw NotFoundException("Демо-пользователь не найден")
        return issue(user)
    }

    fun demoAccounts(): List<DemoAccount> {
        if (!props.demoMode) return emptyList()
        return users.findDemoAccounts().map {
            DemoAccount(it.login, it.role, it.fullName, it.position, companyName(it.companyId), it.demoScenario)
        }
    }

    fun me(current: CurrentUser): UserView = view(users.findById(current.id) ?: throw NotFoundException("Пользователь не найден — войдите заново"))

    private fun issue(user: User): TokenResponse {
        val now = Instant.now()
        val expiresAt = now.plus(props.jwt.ttl)
        val claims = JwtClaimsSet.builder()
            .issuer(props.jwt.issuer)
            .subject(user.id.toString())
            .issuedAt(now)
            .expiresAt(expiresAt)
            .claim("role", user.role.name)
            .claim("name", user.fullName)
            .apply { user.companyId?.let { claim("companyId", it.toString()) } }
            .build()
        val header = JwsHeader.with(MacAlgorithm.HS256).build()
        val token = encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
        return TokenResponse(token, expiresAt, view(user))
    }

    private fun view(user: User) = UserView(
        user.id, user.login, user.role, user.fullName, user.position, user.companyId, companyName(user.companyId),
    )

    private fun companyName(id: UUID?): String? = id?.let { companies.findById(it) }?.displayName
}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth", description = "Вход и профиль пользователя")
class AuthController(private val auth: AuthService) {

    @PostMapping("/login")
    @Operation(summary = "Вход по логину и паролю", security = [])
    fun login(@Valid @RequestBody request: LoginRequest) = auth.login(request.login, request.password)

    @PostMapping("/demo-login")
    @Operation(summary = "Вход демо-персоны в один клик (только в демо-режиме)", security = [])
    fun demoLogin(@Valid @RequestBody request: DemoLoginRequest) = auth.demoLogin(request.login)

    @GetMapping("/demo-accounts")
    @Operation(summary = "Демо-персоны и сотрудники для панели быстрого входа (только в демо-режиме)", security = [])
    fun demoAccounts() = auth.demoAccounts()

    @GetMapping("/me")
    @Operation(summary = "Текущий пользователь")
    fun me(@AuthenticationPrincipal jwt: Jwt) = auth.me(CurrentUser.from(jwt))
}
