package ru.smartcredit.api.config

import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.AccessDeniedHandler

/**
 * Stateless API: короткоживущий JWT (HS256), роль — в claim `role`.
 * Клиент работает только с разделом client API, сотрудники банка — с разделом bank.
 */
@Configuration
class SecurityConfig {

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
