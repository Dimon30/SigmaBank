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
    val documents: Documents = Documents(),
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

    /** Документы клиента: где лежат файлы и как распознаются сканы. */
    data class Documents(
        val dir: String = "/data/documents",
        val ocrCommand: String = "tesseract",
        val ocrLanguages: String = "rus+eng",
        val ocrTimeout: Duration = Duration.ofSeconds(60),
        /** Сколько страниц распознавать — нужные показатели в формах на первых страницах. */
        val maxPages: Int = 3,
        val maxPerApplication: Int = 10,
    )
}
