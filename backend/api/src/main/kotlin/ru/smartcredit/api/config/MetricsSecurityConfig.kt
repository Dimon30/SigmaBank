package ru.smartcredit.api.config

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain

@Configuration
class MetricsSecurityConfig {
    /** Scrape разрешён только на внутреннем management-порту, не на публичном API. */
    @Bean
    @Order(0)
    fun metricsSecurity(http: HttpSecurity): SecurityFilterChain = http
        .securityMatcher(EndpointRequest.to("prometheus"))
        .authorizeHttpRequests { it.anyRequest().access { _, context ->
            org.springframework.security.authorization.AuthorizationDecision(context.request.localPort == 9091)
        } }
        .build()

}
