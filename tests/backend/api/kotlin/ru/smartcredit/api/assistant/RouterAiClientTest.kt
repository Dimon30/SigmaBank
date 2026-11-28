package ru.smartcredit.api.assistant

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.assistant.budget.RouterAiBudget
import ru.smartcredit.api.assistant.budget.RouterAiQuote
import ru.smartcredit.api.assistant.budget.RouterAiTariffs
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.UUID

class RouterAiClientTest {
    private val json = Jsonb(JsonMapper.builder().build())
    private val tariffs = mockk<RouterAiTariffs>()
    private val budget = mockk<RouterAiBudget>(relaxUnitFun = true)
    private val http = mockk<RouterAiHttp>()
    private val options = AppProperties.Llm(provider = AppProperties.LlmProvider.ROUTERAI,
        routerAi = AppProperties.RouterAi(apiKey = "test-credential"))
    private val client = RouterAiClient(AppProperties(llm = options), json, tariffs, budget, http)
    private val model = options.routerAi.model
    private val quote = RouterAiQuote("openai", BigDecimal("5.24"))
    private val reservation = UUID.randomUUID()
    private val timeout = Duration.ofSeconds(2)
    private val schema = mapOf("type" to "object")
    private val content = """{"amount":2000000}"""
    private val facts = "2 млн; 12 месяцев"

    private fun call(client: RouterAiClient = this.client) = client.chat("system", facts, schema, 120, timeout)
    private fun allowDispatch() {
        every { tariffs.quote(RouterAiClient.BASE_URL, model, 120, timeout) } returns quote
        every { budget.reserve(model, quote.maxCostRub) } returns reservation
    }

    private fun response(code: Int, text: String): HttpResponse<String> = mockk {
        every { statusCode() } returns code
        every { body() } returns text
    }

    private fun reply(cost: Any? = null, finish: String = "stop"): String = json.write(mapOf(
        "choices" to listOf(mapOf("finish_reason" to finish, "message" to mapOf("content" to content))),
        "usage" to if (cost == null) emptyMap() else mapOf("cost" to cost),
    ))

    @Test
    fun `фиксирует маршрут и лимит генерации и учитывает фактическую стоимость`() {
        allowDispatch()
        val body = slot<String>()
        every { http.post(options.routerAi.apiKey, capture(body), timeout) } returns response(200, reply(BigDecimal("0.037")))
        assertThat(call()).isEqualTo(content)
        val request = json.tree(body.captured)
        assertThat(request.path("model").asString()).isEqualTo(model)
        assertThat(request.path("max_tokens").asInt()).isEqualTo(120)
        assertThat(request.path("stream").asBoolean()).isFalse()
        assertThat(request.at("/provider/only").toList().map { it.asString() }).containsExactly(quote.provider)
        assertThat(request.at("/provider/allow_fallbacks").asBoolean(true)).isFalse()
        assertThat(request.at("/response_format/type").asString()).isEqualTo("json_schema")
        assertThat(request.at("/response_format/json_schema/strict").asBoolean()).isTrue()
        assertThat(request.at("/response_format/json_schema/schema/additionalProperties").asBoolean(true)).isFalse()
        assertThat(request.path("messages").toList().map { it.path("content").asString() }).containsExactly("system", facts)
        assertThat(body.captured).doesNotContain(options.routerAi.apiKey)
        verifyOrder {
            tariffs.quote(RouterAiClient.BASE_URL, model, 120, timeout)
            budget.reserve(model, quote.maxCostRub)
            http.post(options.routerAi.apiKey, any(), timeout)
            budget.settle(reservation, BigDecimal("0.037"))
        }
        verify(exactly = 1) { http.post(any(), any(), any()) }
    }

    @Test
    fun `пустой ключ отключение и локальный режим обходятся без внешнего запроса`() {
        for (config in listOf(options.copy(routerAi = AppProperties.RouterAi()), options.copy(enabled = false),
                options.copy(provider = AppProperties.LlmProvider.OLLAMA))) {
            assertThat(call(RouterAiClient(AppProperties(llm = config), json, tariffs, budget, http))).isNull()
        }
        verify(exactly = 0) { tariffs.quote(any(), any(), any(), any()) }
        verify(exactly = 0) { budget.reserve(any(), any()) }
        verify(exactly = 0) { http.post(any(), any(), any()) }
    }

    @Test
    fun `без тарифа или без резерва генерация не запускается`() {
        every { tariffs.quote(any(), any(), any(), any()) } returns null andThen quote
        every { budget.reserve(model, quote.maxCostRub) } returns null
        repeat(2) { assertThat(call()).isNull() }
        verify(exactly = 1) { budget.reserve(model, quote.maxCostRub) }
        verify(exactly = 0) { http.post(any(), any(), any()) }
    }

    @Test
    fun `ошибки авторизации лимит поставщика таймаут и нечитаемый ответ сохраняют резерв`() {
        allowDispatch()
        every { http.post(any(), any(), any()) } returns response(401, "") andThen response(429, "") andThen
            response(200, "{") andThenThrows HttpTimeoutException("timeout")
        repeat(4) { assertThat(call()).isNull() }
        verify(exactly = 4) { budget.reserve(model, quote.maxCostRub) }
        verify(exactly = 4) { http.post(any(), any(), any()) }
        verify(exactly = 0) { budget.settle(any(), any()) }
    }

    @Test
    fun `ответ без подтверждённой цены не освобождает резерв`() {
        allowDispatch()
        every { http.post(any(), any(), any()) } returns response(200, reply()) andThen
            response(200, reply("unknown")) andThen response(200, reply(-1))
        repeat(3) { assertThat(call()).isEqualTo(content) }
        verify(exactly = 0) { budget.settle(any(), any()) }
    }

    @Test
    fun `обрезанный ответ оплачен но не попадает в предложение`() {
        allowDispatch()
        every { http.post(any(), any(), any()) } returns response(200, reply("0.02", "length"))
        assertThat(call()).isNull()
        verify(exactly = 1) { budget.settle(reservation, BigDecimal("0.02")) }
        verify(exactly = 1) { http.post(any(), any(), any()) }
    }
}
