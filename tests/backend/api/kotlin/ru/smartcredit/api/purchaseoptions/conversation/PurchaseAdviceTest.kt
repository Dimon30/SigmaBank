package ru.smartcredit.api.purchaseoptions.conversation

import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.assistant.LlmClient
import ru.smartcredit.api.assistant.RouterAiClient
import ru.smartcredit.api.checkout.AdjustmentRole
import ru.smartcredit.api.checkout.OrderLine
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.purchaseoptions.*
import ru.smartcredit.api.runtime.BackgroundJobs
import ru.smartcredit.api.runtime.RuntimeRole
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress

class PurchaseAdviceTest {
    private val json = Jsonb(JsonMapper.builder().build())
    private val oven = OrderLine("core-private", "Печь с установкой", 17_000_000.toBigDecimal(), 1)
    private val feeder = OrderLine("option-private", "Модуль автоматической подачи", 5_000_000.toBigDecimal(), 1)
    private val items = listOf(oven, feeder)
    private val planned = 2_000_000.toBigDecimal()
    private val original = 22_000_000.toBigDecimal()
    private val rules = mapOf(oven.sku to PurchaseItemRule(AdjustmentRole.PLEDGED),
        feeder.sku to PurchaseItemRule(AdjustmentRole.OPTIONAL, setOf(oven.sku)))
    private val options = PurchaseCombinations.candidates(items, 15_000_000.toBigDecimal(), planned, true, rules)
    private val raw = PurchaseOptionsView(true, "revision", 15_000_000.toBigDecimal(), planned, original, options, itemRules = rules)

    @Test fun `no chat is needed for cards and hard priorities survive later questions`() {
        val config = AppProperties(llm = AppProperties.Llm(enabled = false))
        val advisor = PurchaseOptionAdvisor(mockk(), PurchaseRankingModel(config, mockk(), mockk(), json))
        val fresh = PurchasePriorities()
        assertThat(advisor.recommend(raw, fresh).options.map { it.totalRub.toInt() }).containsExactly(17_000_000, 22_000_000)
        val budget = PurchasePreferenceReader.read(fresh, "Банк дал 15 млн, я готов вложить до 2,5 млн своих", items, planned)
        assertThat(budget.maxOwnRub).isEqualByComparingTo("2500000")
        val required = PurchasePreferenceReader.read(fresh, "Без автоподачи цех не запустим", items, planned)
        assertThat(advisor.recommend(raw, required).options).hasSize(1)
        assertThat(PurchasePreferenceReader.read(fresh, "Автоподача нужна для работы без оператора", items, planned).required)
            .containsEntry(feeder.sku, 1)
        assertThat(PurchasePreferenceReader.read(fresh, "Печь без модуля", items, planned).omitted).containsExactly(feeder.sku)
        val limited = PurchasePreferenceReader.read(required, "своих больше трёх миллионов нет", items, planned)
        val unavailable = advisor.recommend(raw, limited)
        assertThat(unavailable.options).isEmpty()
        assertThat(unavailable.advice!!.replace(Regex("\\s|\\u00a0"), "")).contains("4000000")
        val later = PurchasePreferenceReader.read(limited, "Сколько останется?", items, planned)
        assertThat(later).isEqualTo(limited)
        val changed = PurchasePreferenceReader.read(later, "Тогда модуль можно отложить", items, planned)
        assertThat(advisor.recommend(raw, changed).options.map { it.totalRub.toInt() }).containsExactly(17_000_000)
    }

    @Test fun `private local model reads indirect intent without storing the prompt in the job queue`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val jobs = mockk<BackgroundJobs>()
        var input = ""
        val phrase = "Ночью линия будет работать без оператора"
        var reply = json.write(mapOf("changes" to listOf(mapOf("index" to 1, "action" to "REQUIRED", "quote" to phrase))))
        server.createContext("/api/tags") { it.sendResponseHeaders(200, -1); it.close() }
        server.createContext("/api/show") { it.sendResponseHeaders(404, -1); it.close() }
        server.createContext("/api/chat") { exchange ->
            input = exchange.requestBody.reader().readText()
            val body = json.write(mapOf("message" to mapOf("content" to reply))).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val config = AppProperties(llm = AppProperties.Llm(baseUrl = "http://127.0.0.1:${server.address.port}"))
            val client = LlmClient(config, json, mockk(relaxed = true), RuntimeRole("api", true), jobs)
            val model = PurchaseIntentModel(config, client, json)
            fun read() = model.interpret("$phrase. Мой адрес buyer@example.test", "", items, listOf("Линия для цеха"),
                PurchasePriorities(), PurchasePriorities())
            assertThat(read().required).containsEntry(feeder.sku, 1)
            assertThat(input).contains("Линия для цеха").doesNotContain("buyer@example.test", oven.sku, feeder.sku)
            verify(exactly = 0) { jobs.enqueue(any(), any(), any()) }
            reply = """{"changes":[{"index":59,"action":"OMIT","quote":"выдуманная цитата"}]}"""
            assertThat(read()).isEqualTo(PurchasePriorities())
        } finally { server.stop(0) }
    }

    @Test fun `external model gets anonymous features and only a valid permutation is accepted`() {
        val config = AppProperties(llm = AppProperties.Llm(provider = AppProperties.LlmProvider.ROUTERAI))
        val local = mockk<LlmClient>()
        val remote = mockk<RouterAiClient>()
        val payload = io.mockk.slot<String>()
        every { remote.chat(any(), capture(payload), any(), any(), any()) } returnsMany listOf(null, """{"order":[0,19]}""", """{"order":[1,0]}""")
        val model = PurchaseRankingModel(config, local, remote, json)
        assertThat(model.rank(options, original, planned, rules)).isEqualTo(options)
        assertThat(model.rank(options, original, planned, rules)).isEqualTo(options)
        assertThat(model.rank(options, original, planned, rules)).isEqualTo(options.reversed())
        assertThat(payload.captured).contains("OPTIONAL", "PLEDGED").doesNotContain(oven.name, feeder.name, oven.sku, feeder.sku)
        assertThat(PurchaseIntentModel(config, local, json).interpret("секретный текст", "", items, emptyList(),
            PurchasePriorities(), PurchasePriorities())).isEqualTo(PurchasePriorities())
        verify(exactly = 0) { local.privatePurchaseChat(any(), any(), any(), any(), any()) }
    }
}
