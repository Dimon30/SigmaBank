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
class AccessTokenIssuer(private val encoder: JwtEncoder, private val props: AppProperties) {
    fun issue(user: User, view: UserView): TokenResponse {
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
        return TokenResponse(token, expiresAt, view)
    }

}

@Service
class UserPresentation(private val companies: CompanyRepository) {
    fun view(user: User) = UserView(
        user.id, user.login, user.role, user.fullName, user.position, user.companyId, companyName(user.companyId),
    )

    fun companyName(id: UUID?): String? = id?.let { companies.findById(it) }?.displayName
}
