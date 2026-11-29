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
    val requireHttps: Boolean = false,
    val llm: Llm = Llm(),
    val events: Events = Events(),
) {
    data class Events(val maxSubscribers: Int = 512, val maxPerUser: Int = 8) {
        init {
            require(maxSubscribers > 0 && maxPerUser in 1..maxSubscribers) { "Invalid SSE subscription limits" }
        }
    }

    data class Jwt(
        val secret: String = "change-me-local-demo-secret-at-least-32-bytes",
        val ttl: Duration = Duration.ofHours(8),
        val issuer: String = "smart-credit",
    )

    data class Integrations(
        val mocksBaseUrl: String = "http://localhost:8090",
        val kontragentProApiKey: String = "",
        val connectTimeout: Duration = Duration.ofSeconds(2),
        val readTimeout: Duration = Duration.ofSeconds(5),
    )

    /**
     * Локальная LLM с открытыми весами (Ollama). Необязательна: при недоступности или таймауте
     * ответы формируются по шаблонам. В модель передаются только нужные факты: ФИО не передаются, а ИНН, номера счетов,
     * телефоны и email вырезаются из текстов (Redact).
     */
    enum class LlmProvider { OLLAMA, ROUTERAI }

    class RouterAi(
        val model: String = "openai/gpt-4o-mini",
        val apiKey: String = "",
        val dailyLimitRub: java.math.BigDecimal = java.math.BigDecimal("600"),
    )

    data class Llm(
        val provider: LlmProvider = LlmProvider.OLLAMA,
        val routerAi: RouterAi = RouterAi(),
        val enabled: Boolean = true,
        val baseUrl: String = "http://localhost:11434",
        val model: String = "qwen3:4b-instruct-2507-q4_K_M",
        val connectTimeout: Duration = Duration.ofSeconds(2),
        /** Разбор задачи клиента — короткий JSON. */
        val parseTimeout: Duration = Duration.ofSeconds(20),
        /** Объяснение решения и саммари досье — до нескольких предложений. */
        val answerTimeout: Duration = Duration.ofSeconds(45),
    )

    /** Документы клиента: где лежат файлы и как распознаются сканы. */
    data class Documents(
        val dir: String = "/data/documents",
        val tempDir: String = dir + "/.tmp",
        val masterKeyFile: String = System.getProperty("user.home") + "/.smart-credit/document-master-key",
        val ocrCommand: String = "tesseract",
        val ocrLanguages: String = "rus+eng",
        val ocrTimeout: Duration = Duration.ofSeconds(60),
        /** Сколько страниц распознавать — нужные показатели в формах на первых страницах. */
        val maxPages: Int = 3,
        val maxPerApplication: Int = 10,
    )
}
