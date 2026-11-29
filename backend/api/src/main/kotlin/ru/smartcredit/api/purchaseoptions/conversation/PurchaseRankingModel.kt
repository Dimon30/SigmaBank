package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.stereotype.Component
import ru.smartcredit.api.assistant.LlmClient
import ru.smartcredit.api.assistant.RouterAiClient
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.purchaseoptions.PurchaseOption
import ru.smartcredit.api.purchaseoptions.PurchaseItemRule
import java.math.BigDecimal
import java.time.Duration

@Component
internal class PurchaseRankingModel(
    private val config: AppProperties, private val local: LlmClient,
    private val remote: RouterAiClient, private val json: Jsonb,
) {
    // Only synthetic feature vectors are retained. They contain no application or actor identifiers.
    private val cache = object : LinkedHashMap<String, List<Int>>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Int>>?) = size > 128
    }

    fun rank(candidates: List<PurchaseOption>, originalTotal: BigDecimal, planned: BigDecimal,
        rules: Map<String, PurchaseItemRule>): List<PurchaseOption> {
        if (!config.llm.enabled || candidates.size < 2) return candidates
        // Never send raw chat, order names, real SKU IDs, company data or bank dossiers, including to a local worker.
        val prompt = json.write(candidates.mapIndexed { index, option ->
            mapOf("index" to index, "withinPlan" to (option.ownFundsRub <= planned),
                "complete" to (option.totalRub.compareTo(originalTotal) == 0), "extraOwnRub" to option.extraOwnRub,
                "positions" to option.items.map { line -> mapOf("units" to line.quantity,
                    "role" to (rules[line.sku]?.adjustmentRole?.name ?: "FIXED"),
                    "dependencies" to (rules[line.sku]?.requiresSkus?.size ?: 0)) })
        })
        val cached = synchronized(cache) { cache[prompt] }
        if (cached != null) return cached.map(candidates::get)
        val timeout = minOf(config.llm.parseTimeout, Duration.ofSeconds(3))
        val reply = when (config.llm.provider) {
            AppProperties.LlmProvider.OLLAMA -> local.privatePurchaseChat(INSTRUCTION, prompt, SCHEMA, 100, timeout)
            AppProperties.LlmProvider.ROUTERAI -> remote.chat(INSTRUCTION, prompt, SCHEMA, 100, timeout)
        } ?: return candidates
        val order = runCatching {
            val array = json.tree(reply).path("order")
            require(array.isArray && array.size() == candidates.size)
            (0 until array.size()).map { index -> array.get(index).also { require(it.isIntegralNumber) }.asInt() }
                .also { require(it.sorted() == candidates.indices.toList()) }
        }.getOrNull() ?: return candidates
        synchronized(cache) { cache[prompt] = order }
        return order.map(candidates::get)
    }

    private companion object {
        const val INSTRUCTION = "Оцени допустимые комплектации покупки. Сначала сохрани основную функцию и уложись " +
            "в запланированные собственные средства. Если подходят несколько вариантов, учти сохранённую автоматизацию " +
            "и доплату. Верни JSON order со всеми индексами ровно один раз в порядке полезности."
        val SCHEMA = mapOf("type" to "object", "required" to listOf("order"), "properties" to mapOf(
            "order" to mapOf("type" to "array", "items" to mapOf("type" to "integer"))))
    }
}
