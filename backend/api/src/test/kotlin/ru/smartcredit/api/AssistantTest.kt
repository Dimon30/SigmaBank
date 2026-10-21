package ru.smartcredit.api

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.assistant.AnswerSource
import ru.smartcredit.api.assistant.Redact
import ru.smartcredit.api.assistant.TaskParser
import ru.smartcredit.api.product.Purpose
import java.net.InetSocketAddress

/** Шаблонный режим — LLM выключена (как без профиля ai). */
class AssistantFallbackTest : ApiTest() {

    @Test
    fun `разбор задачи по ключевым словам, суммам и срокам`() {
        TaskParser.parse("Нужно 1,5 млн на закупку товара на 2 года").let {
            assertThat(it.purpose).isEqualTo(Purpose.WORKING_CAPITAL)
            assertThat(it.amount).isEqualByComparingTo("1500000")
            assertThat(it.termMonths).isEqualTo(24)
            assertThat(it.source).isEqualTo(AnswerSource.TEMPLATE)
        }
        TaskParser.parse("Хочу купить станок за 3 500 000 рублей, срок 36 мес").let {
            assertThat(it.purpose).isEqualTo(Purpose.EQUIPMENT)
            assertThat(it.amount).isEqualByComparingTo("3500000")
            assertThat(it.termMonths).isEqualTo(36)
        }
        TaskParser.parse("Кассовый разрыв: покупатели платят позже, нужно 800 тыс на полгода").let {
            assertThat(it.purpose).isEqualTo(Purpose.CASH_GAP)
            assertThat(it.amount).isEqualByComparingTo("800000")
            assertThat(it.termMonths).isEqualTo(6)
        }
        assertThat(TaskParser.parse("нужно 900 тысяч на ремонт зала, верну за полтора года").termMonths).isEqualTo(18)
        assertThat(TaskParser.parse("закупка товара, отдадим года два с половиной").termMonths).isEqualTo(30)
        assertThat(TaskParser.parse("оборудование на три года").termMonths).isEqualTo(36)
        TaskParser.parse("Хотим открыть вторую кофейню").let {
            assertThat(it.purpose).isEqualTo(Purpose.EXPANSION)
            assertThat(it.amount).isNull()
            assertThat(it.termMonths).isNull()
        }
    }

    @Test
    fun `в модель не уходят ИНН, телефоны и email, суммы остаются`() {
        assertThat(Redact.text("ИНН в документе (019910010109) не совпадает с ИНН компании 0199100220"))
            .isEqualTo("ИНН в документе (…) не совпадает с ИНН компании …")
        assertThat(Redact.text("Позвоните: +7 (912) 345-67-89 или 8 912 345 67 89, почта n.lebedev@example.com"))
            .isEqualTo("Позвоните: … или …, почта …")
        assertThat(Redact.text("Нужно 3 500 000 ₽ или 8 500 000 ₽ на 24 мес.")).isEqualTo("Нужно 3 500 000 ₽ или 8 500 000 ₽ на 24 мес.")
    }

    @Test
    fun `без LLM — объяснение и саммари по шаблону, саммари клиенту недоступно`() {
        val client = tokenFor("demo-coffee")
        mvc.post("/api/v1/client/assistant/parse") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"text":"Нужно 2 млн на новое оборудование на 3 года"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.purpose") { value("EQUIPMENT") }
            jsonPath("$.amount") { value(2000000) }
            jsonPath("$.termMonths") { value(36) }
            jsonPath("$.source") { value("TEMPLATE") }
        }

        val draft = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1000000,"termMonths":12,"purpose":"WORKING_CAPITAL"}"""
        }.andReturn().response.contentAsString
        val id = mapper.readTree(draft).get("id").asString()
        mvc.get("/api/v1/client/applications/$id/explanation") { header("Authorization", "Bearer $client") }.andExpect {
            status { isOk() }
            jsonPath("$.source") { value("TEMPLATE") }
            jsonPath("$.text") { isNotEmpty() }
        }
        mvc.get("/api/v1/bank/applications/$id/summary") { header("Authorization", "Bearer $client") }
            .andExpect { status { isForbidden() } }
    }
}

/** Фейковый сервер Ollama: проверяем запрос к /api/chat и разбор ответа модели. */
object FakeOllama {
    @Volatile
    var summaryReply: String = """{"summary":"Производственная компания просит 20 млн на оборудование, залог покрывает сумму.","risks":["Сумма выше авто-лимита"],"strengths":["Чистая кредитная история"],"questions":["Подтвердить стоимость залога"]}"""

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/tags") { ex -> reply(ex, """{"models":[]}""") }
        createContext("/api/show") { ex -> reply(ex, """{"capabilities":["completion"]}""") }
        createContext("/api/chat") { ex ->
            val body = ex.requestBody.readAllBytes().decodeToString()
            val content = when {
                "\"risks\"" in body -> summaryReply
                "\"purpose\"" in body && "\"format\"" in body -> """{"purpose":"EQUIPMENT","amount":3000000,"termMonths":36}"""
                else -> "Заявка на проверке: банк собирает сведения из реестров. Делать ничего не нужно — результат появится здесь."
            }
            val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
            reply(ex, """{"message":{"role":"assistant","content":"$escaped"},"done":true}""")
        }
        start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    private fun reply(ex: com.sun.net.httpserver.HttpExchange, body: String) {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}

class AssistantLlmTest : ApiTest() {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun llm(registry: DynamicPropertyRegistry) {
            registry.add("app.llm.enabled") { "true" }
            registry.add("app.llm.base-url") { FakeOllama.baseUrl }
            registry.add("app.llm.model") { "test-model" }
        }
    }

    @Test
    fun `с LLM — ответы помечены как ИИ, некорректный ответ модели заменяется шаблоном`() {
        val client = tokenFor("demo-metal")
        mvc.post("/api/v1/client/assistant/parse") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"text":"Нужен станок с ЧПУ, около трёх миллионов, лет на три"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.source") { value("AI") }
            jsonPath("$.purpose") { value("EQUIPMENT") }
            jsonPath("$.amount") { value(3000000) }
        }

        val draft = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"INVESTMENT","amount":20000000,"termMonths":60,"purpose":"EQUIPMENT"}"""
        }.andReturn().response.contentAsString
        val id = mapper.readTree(draft).get("id").asString()
        mvc.get("/api/v1/client/applications/$id/explanation") { header("Authorization", "Bearer $client") }.andExpect {
            jsonPath("$.source") { value("AI") }
            jsonPath("$.model") { value("test-model") }
        }

        // Черновик в досье не попадает — заполним и отправим заявку, чтобы аналитик её видел
        val analyst = tokenFor("analyst")
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $client")
            header("If-Match", mapper.readTree(draft).get("version").asLong().toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"bkiConsent":true,"form":{"finance":{"annualRevenue":86400000,"netProfit":7400000,"monthlyLoanPayments":0},
                "collateral":{"type":"EQUIPMENT","value":22000000},"confirmations":{"dataAccurate":true}}}"""
        }.andExpect { status { isOk() } }
        mvc.post("/api/v1/client/applications/$id/submit") {
            header("Authorization", "Bearer $client")
            header("Idempotency-Key", java.util.UUID.randomUUID().toString())
        }.andExpect { status { isOk() } }
        mvc.get("/api/v1/bank/applications/$id/summary") { header("Authorization", "Bearer $analyst") }.andExpect {
            status { isOk() }
            jsonPath("$.source") { value("AI") }
            jsonPath("$.risks[0]") { value("Сумма выше авто-лимита") }
            jsonPath("$.questions.length()") { value(1) }
        }

        // Модель вернула не JSON — саммари по шаблону (новый ключ кэша — после нового события)
        FakeOllama.summaryReply = "не json"
        mvc.post("/api/v1/client/applications/$id/cancel") { header("Authorization", "Bearer $client") }
        val body = mvc.get("/api/v1/bank/applications/$id/summary") { header("Authorization", "Bearer $analyst") }
            .andReturn().response.contentAsString
        assertThat(mapper.readTree(body).get("source").asString()).isEqualTo("TEMPLATE")
        assertThat(mapper.readTree(body).get("summary").asString()).contains("Запрошено")
    }
}
