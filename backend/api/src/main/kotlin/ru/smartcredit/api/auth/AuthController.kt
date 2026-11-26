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
    private val presentation: UserPresentation,
    private val issuer: AccessTokenIssuer,
    private val passwords: PasswordEncoder,
) {
    fun login(login: String, password: String): TokenResponse {
        val user = users.findByLogin(login)?.takeIf { passwords.matches(password, it.passwordHash) }
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Неверный логин или пароль")
        return issue(user)
    }

    fun issue(user: User): TokenResponse = issuer.issue(user, presentation.view(user))

}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth", description = "Вход и профиль пользователя")
class AuthController(private val auth: AuthService) {

    @PostMapping("/login")
    @Operation(summary = "Вход по логину и паролю", security = [])
    fun login(@Valid @RequestBody request: LoginRequest) = auth.login(request.login, request.password)

}
