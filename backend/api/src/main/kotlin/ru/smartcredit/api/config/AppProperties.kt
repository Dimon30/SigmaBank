package ru.smartcredit.api.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app")
data class AppProperties(
    val version: String = "dev",
    /** Демо-режим: вход персон в один клик, засев демо-данных, задержки этапов конвейера. */
    val demoMode: Boolean = true,
    val jwt: Jwt = Jwt(),
    val integrations: Integrations = Integrations(),
) {
    data class Jwt(
        val secret: String = "change-me-local-demo-secret-at-least-32-bytes",
        val ttl: Duration = Duration.ofHours(8),
        val issuer: String = "smart-credit",
    )

    data class Integrations(
        val mocksBaseUrl: String = "http://localhost:8090",
        val connectTimeout: Duration = Duration.ofSeconds(2),
        val readTimeout: Duration = Duration.ofSeconds(5),
    )
}
