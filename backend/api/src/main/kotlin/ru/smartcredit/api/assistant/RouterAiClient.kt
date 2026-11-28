package ru.smartcredit.api.assistant

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import ru.smartcredit.api.assistant.budget.RouterAiBudget
import ru.smartcredit.api.assistant.budget.RouterAiTariffs
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Единственный платный вызов. Адрес назначения фиксирован, переходы по редиректам отключены. */
@Component
class RouterAiHttp {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER).build()

    fun post(key: String, body: String, timeout: Duration): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("${RouterAiClient.BASE_URL}/chat/completions"))
            .timeout(timeout)
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }
}

@Component
class RouterAiClient(
    private val props: AppProperties,
    private val json: Jsonb,
    private val tariffs: RouterAiTariffs,
    private val budget: RouterAiBudget,
    private val http: RouterAiHttp,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun chat(system: String, user: String, schema: Map<String, Any?>, maxTokens: Int, timeout: Duration): String? {
        val config = props.llm.routerAi
        if (!props.llm.enabled || props.llm.provider != AppProperties.LlmProvider.ROUTERAI || config.apiKey.isBlank()) return null
        return try {
            val quote = tariffs.quote(BASE_URL, config.model, maxTokens, timeout) ?: return null
            val body = json.write(mapOf(
                "model" to config.model, "stream" to false, "max_tokens" to maxTokens, "temperature" to 0,
                "provider" to mapOf("only" to listOf(quote.provider), "allow_fallbacks" to false),
                "messages" to listOf(mapOf("role" to "system", "content" to system), mapOf("role" to "user", "content" to user)),
                "response_format" to mapOf("type" to "json_schema", "json_schema" to mapOf(
                    "name" to "credit_terms", "strict" to true, "schema" to schema + ("additionalProperties" to false))),
            ))
            val reservation = budget.reserve(config.model, quote.maxCostRub) ?: return null
            val response = http.post(config.apiKey, body, timeout)
            if (response.statusCode() != 200) return null
            val reply = json.tree(response.body())
            reply.at("/usage/cost").asString("").toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
                ?.let { budget.settle(reservation, it) }
            if (reply.at("/choices/0/finish_reason").asString("") != "stop") return null
            reply.at("/choices/0/message/content").takeIf { it.isString }?.asString()?.takeIf { it.isNotBlank() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: Exception) {
            // В сообщениях поставщика и исключениях могут быть заголовки и данные задачи.
            log.warn("Использован шаблон помощника при ошибке RouterAI ({})", e.javaClass.simpleName)
            null
        }
    }

    companion object {
        const val BASE_URL = "https://routerai.ru/api/v1"
    }
}
