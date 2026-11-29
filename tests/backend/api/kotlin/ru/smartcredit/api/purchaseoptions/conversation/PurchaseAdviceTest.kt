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

    @Test fun `questions and permission to defer do not make an accessory mandatory or forbidden`() {
        fun read(text: String, previous: PurchasePriorities = PurchasePriorities()) =
            PurchasePreferenceReader.read(previous, text, items, planned)
        val required = read("Без автоподачи не смогу работать")
        assertThat(required.required).containsEntry(feeder.sku, 1)
        for (flexible in listOf("Модуль теперь не обязателен", "Модуль необязателен", "Автоподачу можно отложить")) {
            assertThat(read(flexible, required)).isEqualTo(PurchasePriorities())
        }
        val omitted = read("Исключить модуль из заказа", required)
        assertThat(omitted.omitted).containsExactly(feeder.sku)
        assertThat(read("Сколько нужно своих, чтобы оставить модуль?", omitted)).isEqualTo(omitted)
        assertThat(read("Сколько стоит модуль? Автоподачу оставьте", omitted).required).containsEntry(feeder.sku, 1)
        assertThat(read("Модуль нужен. Сколько стоит заказ?").required).containsEntry(feeder.sku, 1)
        assertThat(read("Нужны три модуля").required).containsEntry(feeder.sku, 3)
    }

    @Test fun `coordinated items share a verb and reaffirming an item preserves its exact count`() {
        val machine = oven.copy(name = "Станок с установкой")
        val basket = listOf(machine, feeder.copy(quantity = 4))
        fun read(text: String, previous: PurchasePriorities = PurchasePriorities()) =
            PurchasePreferenceReader.read(previous, text, basket, planned)
        assertThat(read("Нужны станок и автоподача").required).containsEntry(machine.sku, 1).containsEntry(feeder.sku, 1)
        assertThat(read("Станок и автоподача обязательны").required).containsEntry(machine.sku, 1).containsEntry(feeder.sku, 1)
        val separate = read("Станок сохранить и убрать модуль")
        assertThat(separate.required).containsOnlyKeys(machine.sku)
        assertThat(separate.omitted).containsExactly(feeder.sku)
        val exact = read("Ровно 2 модуля")
        assertThat(read("Автоподача нужна сразу", exact)).isEqualTo(exact)
        val changed = read("Теперь нужен только один модуль", exact)
        assertThat(changed.required).containsEntry(feeder.sku, 1)
        assertThat(changed.maxQuantities).containsEntry(feeder.sku, 1)
    }

    @Test fun `minimum maximum and exact quantities produce distinct feasible baskets`() {
        val basket = listOf(oven, feeder.copy(quantity = 4))
        val advisor = PurchaseOptionAdvisor(mockk(), PurchaseRankingModel(AppProperties(llm = AppProperties.Llm(enabled = false)), mockk(), mockk(), json))
        val view = raw.copy(originalTotalRub = 37_000_000.toBigDecimal(),
            options = PurchaseCombinations.candidates(basket, 15_000_000.toBigDecimal(), planned, true, rules))
        fun counts(text: String): List<Int> {
            val priorities = PurchasePreferenceReader.read(PurchasePriorities(), text, basket, planned)
            return advisor.recommend(view, priorities).options.map { option ->
                option.items.firstOrNull { it.sku == feeder.sku }?.quantity ?: 0
            }
        }
        assertThat(counts("Нужно ровно два модуля")).containsExactly(2)
        assertThat(counts("Нужно ровно два модуля для печи")).containsExactly(2)
        assertThat(counts("Максимум два модуля")).containsExactlyInAnyOrder(0, 1, 2)
        assertThat(counts("Нужно хотя бы два модуля")).containsExactlyInAnyOrder(2, 3, 4)
        assertThat(counts("Нужно ноль модулей")).containsExactly(0)
        assertThat(counts("Нужно ровно пять модулей")).isEmpty()
    }

    @Test fun `bank principal and own funds are separate and a withdrawn ceiling is forgotten`() {
        fun read(text: String, previous: PurchasePriorities = PurchasePriorities()) =
            PurchasePreferenceReader.read(previous, text, items, planned)
        val capped = read("Банк одобрил 15 млн и своих могу добавить 2 млн")
        assertThat(capped.maxOwnRub).isEqualByComparingTo("2000000")
        assertThat(read("Своих максимум 2,5 млн, банк одобрил 15 млн").maxOwnRub).isEqualByComparingTo("2500000")
        assertThat(read("Готов внести 2 500 000 ₽").maxOwnRub).isEqualByComparingTo("2500000")
        assertThat(read("Своих денег не больше семи миллионов").maxOwnRub).isEqualByComparingTo("7000000")
        assertThat(read("Сколько своих нужно при кредите 15 млн?", capped)).isEqualTo(capped)
        assertThat(read("Ограничения по взносу больше нет", capped).maxOwnRub).isNull()
        assertThat(read("Могу доплатить ещё 500 тыс. рублей").maxOwnRub).isEqualByComparingTo("2500000")
        assertThat(read("Без взноса").maxOwnRub).isEqualByComparingTo("0")
    }

    @Test fun `model cannot infer accessories from money or reverse an explicit flexible choice`() {
        val local = mockk<LlmClient>()
        val model = PurchaseIntentModel(AppProperties(), local, json)
        val fresh = PurchasePriorities()
        listOf("Своих денег не больше семи миллионов", "Модуль можно отложить", "Сколько нужно своих, чтобы оставить модуль?").forEach { text ->
            val fallback = PurchasePreferenceReader.read(fresh, text, items, planned)
            assertThat(model.interpret(text, "", listOf(feeder), emptyList(), fresh, fallback)).isEqualTo(fallback)
        }
        verify(exactly = 0) { local.privatePurchaseChat(any(), any(), any(), any(), any()) }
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
            assertThat(input).doesNotContain("Линия для цеха", "buyer@example.test", oven.sku, feeder.sku)
            verify(exactly = 0) { jobs.enqueue(any(), any(), any()) }
            reply = """{"changes":[{"index":59,"action":"OMIT","quote":"выдуманная цитата"}]}"""
            assertThat(read()).isEqualTo(PurchasePriorities())
        } finally { server.stop(0) }
    }

    @Test fun `only references receive relevant past wishes and schema only offers real indices`() {
        val local = mockk<LlmClient>()
        val model = PurchaseIntentModel(AppProperties(), local, json)
        val payload = io.mockk.slot<String>()
        val schema = io.mockk.slot<Map<String, Any?>>()
        every { local.privatePurchaseChat(any(), capture(payload), capture(schema), any(), any()) } returns """{"changes":[]}"""
        val recent = listOf("Сколько нужно своих, чтобы оставить модуль?", "Автоподачу можно отложить", "Ограничения по взносу больше нет")
        fun ask(text: String) = model.interpret(text, "", listOf(feeder), recent, PurchasePriorities(), PurchasePriorities())
        ask("Нужна работа линии ночью без оператора")
        assertThat(json.tree(payload.captured).path("recentQuestions").size()).isZero()
        assertThat(json.tree(json.write(schema.captured)).at("/properties/changes/items/properties/index/enum").toString()).isEqualTo("[0]")
        ask("Без неё не справимся")
        val referenced = json.tree(payload.captured).path("recentQuestions")
        assertThat(referenced.size()).isEqualTo(1)
        assertThat(referenced.get(0).asString()).isEqualTo("Автоподачу можно отложить")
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
