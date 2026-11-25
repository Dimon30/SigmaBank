package ru.smartcredit.api.config

import com.nimbusds.jose.jwk.source.ImmutableSecret
import com.nimbusds.jose.proc.SecurityContext
import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.AccessDeniedHandler
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Stateless API: короткоживущий JWT (HS256), роль — в claim `role`.
 * Клиент работает только с разделом client API, сотрудники банка — с разделом bank.
 */
@Configuration
class SecurityConfig(private val props: AppProperties) {

    /** Scrape разрешён только на внутреннем management-порту, не на публичном API. */
    @Bean
    @Order(0)
    fun metricsSecurity(http: HttpSecurity): SecurityFilterChain = http
        .securityMatcher(EndpointRequest.to("prometheus"))
        .authorizeHttpRequests { it.anyRequest().access { _, context ->
            org.springframework.security.authorization.AuthorizationDecision(context.request.localPort == 9091)
        } }
        .build()

    private val key: SecretKey by lazy {
        val bytes = props.jwt.secret.toByteArray()
        require(bytes.size >= 32) { "app.jwt.secret должен быть не короче 32 байт" }
        SecretKeySpec(bytes, "HmacSHA256")
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun jwtEncoder(): JwtEncoder = NimbusJwtEncoder(ImmutableSecret<SecurityContext>(key))

    @Bean
    fun jwtDecoder(): JwtDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build()

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        val authorities = JwtGrantedAuthoritiesConverter().apply {
            setAuthoritiesClaimName("role")
            setAuthorityPrefix("ROLE_")
        }
        val converter = JwtAuthenticationConverter().apply { setJwtGrantedAuthoritiesConverter(authorities) }

        return http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                // Асинхронные и error-диспетчеризации (SSE, ошибки) уже прошли проверку на исходном запросе
                it.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                it.requestMatchers(
                    "/actuator/health/**", "/actuator/info",
                    "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html",
                    "/api/v1/system/**",
                ).permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/demo-login", "/api/v1/auth/register").permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/telemetry/vitals").permitAll()
                it.requestMatchers(HttpMethod.GET, "/api/v1/auth/demo-accounts", "/api/v1/auth/registration/company").permitAll()
                it.requestMatchers(HttpMethod.GET, "/api/v1/products", "/api/v1/products/**").permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/products/recommendations", "/api/v1/products/*/calculation").permitAll()
                it.requestMatchers("/api/v1/client/**").hasRole("CLIENT")
                it.requestMatchers("/api/v1/bank/**").hasAnyRole("UNDERWRITER", "HEAD")
                it.requestMatchers("/api/v1/auth/me", "/api/v1/events/**").authenticated()
                it.anyRequest().denyAll()
            }
            .oauth2ResourceServer {
                it.jwt { jwt -> jwt.jwtAuthenticationConverter(converter) }
                it.authenticationEntryPoint(unauthorized())
                it.accessDeniedHandler(forbidden())
            }
            .exceptionHandling {
                it.authenticationEntryPoint(unauthorized())
                it.accessDeniedHandler(forbidden())
            }
            .build()
    }

    private fun unauthorized() = AuthenticationEntryPoint { _, response, _ ->
        response.writeError(HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED", "Требуется вход в систему")
    }

    private fun forbidden() = AccessDeniedHandler { _, response, _ ->
        response.writeError(HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "Недостаточно прав для этого действия")
    }

    private fun HttpServletResponse.writeError(status: Int, code: String, message: String) {
        this.status = status
        contentType = MediaType.APPLICATION_JSON_VALUE
        characterEncoding = "UTF-8"
        writer.write("""{"code":"$code","message":"$message"}""")
    }
}
