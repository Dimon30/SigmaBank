package ru.smartcredit.api.assistant

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import ru.smartcredit.api.observability.RuntimeMetrics

/**
 * Клиент локальной LLM (Ollama, /api/chat). Любая ошибка или таймаут — null: вызывающий код
 * переходит на шаблон. Недоступность запоминается на 30 секунд, чтобы без LLM не ждать таймаутов.
 */
@Component
class LlmClient(private val props: AppProperties, private val json: Jsonb, private val metrics: RuntimeMetrics, private val runtime: ru.smartcredit.api.runtime.RuntimeRole,
    private val jobs: ru.smartcredit.api.runtime.BackgroundJobs) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val http = HttpClient.newBuilder().connectTimeout(props.llm.connectTimeout).build()

    @Volatile
    private var unavailableUntil: Instant = Instant.EPOCH
    private val thinking = ConcurrentHashMap<String, Boolean>()

    val model: String get() = props.llm.model

    fun available(): Boolean {
        if (!props.llm.enabled) return false
        if (Instant.now().isBefore(unavailableUntil)) return false
        val ok = runCatching {
            val request = HttpRequest.newBuilder(URI("${props.llm.baseUrl}/api/tags")).timeout(Duration.ofSeconds(3)).GET().build()
            http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
        }.getOrDefault(false)
        if (!ok) markUnavailable("сервер LLM не отвечает")
        return ok
    }

    /**
     * Ответ модели на один запрос. [schema] — JSON Schema для структурированного ответа (Ollama format);
     * [maxTokens] — ограничение длины, чтобы на CPU ответ укладывался в таймаут.
     */
    fun chat(system: String, user: String, schema: Map<String, Any?>?, maxTokens: Int, timeout: Duration): String? {
        if (runtime.asynchronous && !runtime.runs("assistant")) {
            if (!props.llm.enabled) return null
            val payload=json.write(mapOf("system" to system,"user" to user,"schema" to schema,"maxTokens" to maxTokens,"timeoutMs" to timeout.toMillis()))
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
            val id=jobs.enqueue("LLM","llm:${props.llm.model}:$hash:${System.currentTimeMillis()/300000}",payload)
            return jobs.result(id)?.takeIf { it.isNotEmpty() }
        }
        val started = System.nanoTime()
        var result = "error"
        try {
            val response = chatResponse(system, user, schema, maxTokens, timeout)
            result = if (response == null) "fallback" else "ok"
            return response
        } finally {
            metrics.elapsed("integration.llm", "ollama", result, started)
        }
    }

    /** Private conversation text is never persisted to the background job queue. */
    fun privatePurchaseChat(system: String, user: String, schema: Map<String, Any?>, maxTokens: Int, timeout: Duration): String? {
        if (!props.llm.enabled || props.llm.provider != AppProperties.LlmProvider.OLLAMA) return null
        val host = runCatching { URI(props.llm.baseUrl).host?.lowercase() }.getOrNull() ?: return null
        val trusted = host in setOf("localhost", "[::1]", "ollama", "host.docker.internal") ||
            Regex("""(?:127|10)\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2[0-9]|3[01])\.\d{1,3}\.\d{1,3}""").matches(host)
        if (!trusted) return null
        return chatResponse(system, user, schema, maxTokens, timeout)
    }

    private fun chatResponse(system: String, user: String, schema: Map<String, Any?>?, maxTokens: Int, timeout: Duration): String? {
        if (!available()) return null
        val body = buildMap<String, Any?> {
            put("model", props.llm.model)
            put("stream", false)
            put("keep_alive", "15m")
            put("messages", listOf(mapOf("role" to "system", "content" to system), mapOf("role" to "user", "content" to user)))
            put("options", mapOf("temperature" to 0.2, "num_predict" to maxTokens))
            schema?.let { put("format", it) }
            // У моделей с режимом рассуждений он выключается: нужен короткий ответ, а не цепочка мыслей
            if (supportsThinking()) put("think", false)
        }
        return try {
            val request = HttpRequest.newBuilder(URI("${props.llm.baseUrl}/api/chat"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.write(body)))
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() != 200) {
                log.warn("LLM ответила HTTP {}", response.statusCode())
                return null
            }
            json.tree(response.body()).path("message").path("content").asString("").trim().ifEmpty { null }
        } catch (e: java.net.http.HttpTimeoutException) {
            // На медленном CPU следующий запрос тоже не уложится — 30 с отвечаем по шаблонам, не нагружая стенд
            markUnavailable("не уложилась в ${timeout.toSeconds()} с")
            null
        } catch (e: Exception) {
            markUnavailable(e.javaClass.simpleName)
            null
        }
    }

    private fun supportsThinking(): Boolean = thinking.computeIfAbsent(props.llm.model) { model ->
        runCatching {
            val request = HttpRequest.newBuilder(URI("${props.llm.baseUrl}/api/show"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.write(mapOf("model" to model))))
                .build()
            val caps = json.tree(http.send(request, HttpResponse.BodyHandlers.ofString()).body()).path("capabilities")
            (0 until caps.size()).any { caps.get(it).asString() == "thinking" }
        }.getOrDefault(false)
    }

    private fun markUnavailable(reason: String) {
        if (Instant.now().isAfter(unavailableUntil)) log.info("LLM недоступна ({}), 30 с отвечаем по шаблонам", reason)
        unavailableUntil = Instant.now().plusSeconds(30)
    }
}
