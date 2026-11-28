package ru.smartcredit.api.config

import jakarta.servlet.DispatcherType
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.security.web.SecurityFilterChain

/**
 * Stateless API: короткоживущий JWT (HS256), роль — в claim `role`.
 * Клиент работает только с разделом client API, сотрудники банка — с разделом bank.
 */
@Configuration
class SecurityConfig(private val errors: ApiSecurityErrors, private val runtime: ru.smartcredit.api.runtime.RuntimeRole,
    private val props: AppProperties) {

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        val authorities = JwtGrantedAuthoritiesConverter().apply {
            setAuthoritiesClaimName("role")
            setAuthorityPrefix("ROLE_")
        }
        val converter = JwtAuthenticationConverter().apply { setJwtGrantedAuthoritiesConverter(authorities) }

        return http
            .apply { if (props.requireHttps) redirectToHttps { } }
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                if (runtime.role == "events") {
                    it.requestMatchers("/api/v1/events/**").hasAnyRole("CLIENT", "UNDERWRITER", "HEAD")
                    it.requestMatchers("/actuator/health/**").permitAll()
                    it.anyRequest().denyAll()
                } else if (runtime.role !in setOf("all", "api")) {
                    it.requestMatchers("/actuator/health/**").permitAll()
                    it.anyRequest().denyAll()
                } else {
                // Асинхронные и error-диспетчеризации (SSE, ошибки) уже прошли проверку на исходном запросе
                it.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                it.requestMatchers(
                    "/actuator/health/**", "/actuator/info",
                    "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html",
                    "/api/v1/system/**",
                ).permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/demo-login", "/api/v1/auth/register", "/api/v1/auth/registration-requests/**").permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/public/referrals/preview", "/api/v1/public/orders/preview", "/api/v1/public/shop/orders").permitAll()
                it.requestMatchers(HttpMethod.GET, "/api/v1/public/shop/catalog").permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/telemetry/vitals").permitAll()
                it.requestMatchers(HttpMethod.GET, "/api/v1/auth/demo-accounts", "/api/v1/auth/registration/company").permitAll()
                it.requestMatchers(HttpMethod.PUT, "/api/v1/auth/profile").hasRole("CLIENT")
                it.requestMatchers(HttpMethod.GET, "/api/v1/products", "/api/v1/products/**").permitAll()
                it.requestMatchers(HttpMethod.POST, "/api/v1/products/recommendations", "/api/v1/products/*/calculation").permitAll()
                it.requestMatchers("/api/v1/client/**").hasRole("CLIENT")
                it.requestMatchers("/api/v1/bank/**").hasAnyRole("UNDERWRITER", "HEAD")
                it.requestMatchers("/api/v1/sales/**").hasRole("SALES_AGENT")
                it.requestMatchers("/api/v1/events/**").hasAnyRole("CLIENT", "UNDERWRITER", "HEAD")
                it.requestMatchers("/api/v1/auth/me").authenticated()
                it.anyRequest().denyAll()
                }
            }
            .oauth2ResourceServer {
                it.jwt { jwt -> jwt.jwtAuthenticationConverter(converter) }
                it.authenticationEntryPoint(errors)
                it.accessDeniedHandler(errors)
            }
            .exceptionHandling {
                it.authenticationEntryPoint(errors)
                it.accessDeniedHandler(errors)
            }
            .build()
    }

}
