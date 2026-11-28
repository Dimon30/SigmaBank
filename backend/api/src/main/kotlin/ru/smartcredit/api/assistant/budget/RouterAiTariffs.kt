package ru.smartcredit.api.assistant.budget

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.Jsonb
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

data class RouterAiQuote(val provider: String, val maxCostRub: BigDecimal)

/** Публичная таблица маршрутов RouterAI. Ключ и содержимое заявки для запроса тарифа не нужны. */
@Component
class RouterAiTariffs(private val json: Jsonb) {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    private val modelId = Regex("""[A-Za-z0-9_.-]+/[A-Za-z0-9_.:-]+""")

    fun quote(baseUrl: String, model: String, maxTokens: Int, timeout: Duration): RouterAiQuote? {
        if (!modelId.matches(model) || maxTokens < 1) return null
        val request = HttpRequest.newBuilder(URI("${baseUrl.trimEnd('/')}/models/$model/endpoints"))
            .timeout(minOf(timeout, Duration.ofSeconds(4))).GET().build()
        return try {
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() != 200) null else select(json.tree(response.body()).path("data"), model, maxTokens)
        } catch (_: java.io.IOException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: tools.jackson.core.JacksonException) {
            null
        }
    }

    internal fun select(model: JsonNode, requestedId: String, maxTokens: Int): RouterAiQuote? {
        if (model.path("id").asString("") != requestedId || maxTokens < 1) return null
        val output = model.path("architecture").path("output_modalities")
        if (output.size() != 1 || output.path(0).asString("") != "text") return null
        return model.path("endpoints").mapNotNull { estimate(it, maxTokens) }.minByOrNull { it.maxCostRub }
    }

    private fun estimate(route: JsonNode, maxTokens: Int): RouterAiQuote? {
        val tag = route.path("tag").asString("").takeIf { it.isNotBlank() } ?: return null
        if (route.path("status").asInt(-1) != 0 || route.path("max_completion_tokens").asLong(0) < maxTokens) return null
        val parameters = route.path("supported_parameters").toList().map { it.asString() }
        if ("max_tokens" !in parameters || "response_format" !in parameters) return null
        val tiers = route.path("variable_pricings")
        if (!tiers.isArray || !tiers.isEmpty) return null
        val context = route.path("context_length").asLong(0).takeIf { it > 0 } ?: return null
        val rates = route.path("pricing")
        val units = route.path("pricing_units")
        val tokenPrices = setOf("prompt", "completion", "input_cache_read", "input_cache_write")
        if (!rates.isObject || rates.properties().any { (key, _) -> key !in tokenPrices || units.path(key).asString("") != "token" }) return null
        fun price(name: String) = rates.get(name)?.asString()?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
        val prompt = price("prompt") ?: return null
        val completion = price("completion") ?: return null
        val cache = listOf("input_cache_read", "input_cache_write").filter(rates::has)
            .map { price(it) ?: return null }
        // Резерв покрывает весь контекст маршрута, включая системные токены и кэш.
        val inputCeiling = (prompt + cache.fold(BigDecimal.ZERO, BigDecimal::add)) * context.toBigDecimal()
        val bound = inputCeiling + completion * maxTokens.toBigDecimal()
        return RouterAiQuote(tag, bound)
    }
}
