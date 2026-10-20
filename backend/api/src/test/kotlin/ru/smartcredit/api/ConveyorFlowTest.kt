package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.web.client.RestClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/** Элементы JSON-массива (у JsonNode в Jackson 3 свой метод map — он применяет функцию к самому узлу). */
private fun JsonNode.items(): List<JsonNode> = (0 until size()).map { get(it) }

/** Сквозной прогон конвейера на настоящем HTTP-сервере: заявка → проверки → решение → предложение; события по SSE. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["app.conveyor.stage-delay=0s", "app.conveyor.retry-backoff=200ms", "app.conveyor.poll-interval-ms=100"],
)
@Import(PostgresTestcontainer::class)
class ConveyorFlowTest(@Autowired private val mapper: JsonMapper) {

    @LocalServerPort
    private var port: Int = 0

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registry(registry: DynamicPropertyRegistry) {
            registry.add("app.integrations.mocks-base-url") { FakeRegistry.baseUrl }
        }
    }

    private val http by lazy { RestClient.builder().baseUrl("http://localhost:$port/api/v1").build() }

    private fun token(login: String): String =
        http.post().uri("/auth/demo-login").contentType(MediaType.APPLICATION_JSON).body("""{"login":"$login"}""")
            .retrieve().body(JsonNode::class.java)!!.get("accessToken").asString()

    private fun call(token: String, method: String, path: String, body: String? = null, headers: Map<String, String> = emptyMap()): JsonNode {
        val spec = http.method(org.springframework.http.HttpMethod.valueOf(method)).uri(path)
            .header("Authorization", "Bearer $token").apply { headers.forEach { (k, v) -> header(k, v) } }
        if (body != null) spec.contentType(MediaType.APPLICATION_JSON).body(body)
        return spec.retrieve().body(JsonNode::class.java)!!
    }

    private fun prepare(token: String, amount: Long, revenue: Long): String {
        val draft = call(token, "POST", "/client/applications",
            """{"productCode":"EXPRESS","amount":$amount,"termMonths":24,"purpose":"WORKING_CAPITAL"}""")
        val id = draft.get("id").asString()
        call(token, "PATCH", "/client/applications/$id",
            """{"bkiConsent":true,"form":{"finance":{"annualRevenue":$revenue,"netProfit":1200000,"monthlyLoanPayments":0},
               "confirmations":{"dataAccurate":true}}}""",
            mapOf("If-Match" to draft.get("version").asLong().toString()))
        call(token, "POST", "/client/applications/$id/submit", headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        return id
    }

    private fun awaitStatus(token: String, id: String, vararg statuses: String): JsonNode {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val app = call(token, "GET", "/client/applications/$id")
            if (app.get("status").asString() in statuses) return app
            Thread.sleep(200)
        }
        throw AssertionError("Заявка $id не дошла до ${statuses.toList()}")
    }

    @Test
    fun `кофейня — конвейер одобряет, клиент принимает предложение, события приходят по SSE`() {
        val token = token("demo-coffee")
        val received = ConcurrentLinkedQueue<String>()
        val sse = HttpClient.newHttpClient().sendAsync(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/v1/events/stream"))
                .header("Authorization", "Bearer $token").header("Accept", "text/event-stream").build(),
            HttpResponse.BodyHandlers.ofLines(),
        ).thenAccept { response -> response.body().forEach(received::add) }

        val id = prepare(token, 1_500_000, 9_600_000)
        val app = awaitStatus(token, id, "APPROVED", "COUNTER_OFFER", "MANUAL_REVIEW", "REJECTED", "INFO_REQUESTED")
        assertThat(app.get("status").asString()).isEqualTo("APPROVED")
        assertThat(app.get("offer").get("amount").decimalValue()).isEqualByComparingTo("1500000")
        assertThat(app.get("decision").get("reasons").size()).isPositive()
        assertThat(app.get("timeline").items().map { it.path("title").asString("") }).contains("Сведения получены", "Решение: кредит одобрен")
        val sources = app.get("timeline").items().first { it.path("type").asString("") == "SOURCES_COLLECTED" }.path("description").asString("")
        assertThat(sources).contains("Бюро кредитных историй — получены", "Обороты по счёту в банке — получены")

        val accepted = call(token, "POST", "/client/applications/$id/offer/accept",
            headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        assertThat(accepted.get("status").asString()).isEqualTo("OFFER_ACCEPTED")
        assertThat(accepted.get("stage").get("title").asString()).isEqualTo("Подпишите договор")

        // В ленте — вехи заявки, без промежуточных шагов конвейера
        val feedTitles = call(token, "GET", "/client/feed").get("cards").items().map { it.get("title").asString() }
        assertThat(feedTitles).contains("Вы приняли предложение").doesNotContain("Проверяем данные заявки", "Сведения получены")

        val deadline = System.currentTimeMillis() + 5_000
        while (received.none { it.contains(id) && it.contains("OFFER_ACCEPTED") } && System.currentTimeMillis() < deadline) Thread.sleep(100)
        sse.cancel(true)
        assertThat(received.filter { it.startsWith("data:") && it.contains(id) }.size).isGreaterThanOrEqualTo(5)
        assertThat(received.any { it.contains("OFFER_ACCEPTED") }).isTrue()
    }

    @Test
    fun `магазин без подтверждённой выручки — запрос документов, ответ, решение`() {
        val token = token("demo-market")
        val id = prepare(token, 5_000_000, 14_000_000)
        val requested = awaitStatus(token, id, "INFO_REQUESTED", "APPROVED", "COUNTER_OFFER", "MANUAL_REVIEW", "REJECTED")
        assertThat(requested.get("status").asString()).isEqualTo("INFO_REQUESTED")
        assertThat(requested.get("infoRequest").get("requiredDocuments").size()).isPositive()

        call(token, "POST", "/client/applications/$id/info-response",
            """{"answer":"Загружу декларацию по УСН за 2025 год; выручка за 13 месяцев — около 14 млн"}""")
        val decided = awaitStatus(token, id, "APPROVED", "COUNTER_OFFER", "MANUAL_REVIEW", "REJECTED")
        assertThat(decided.get("status").asString()).isIn("APPROVED", "COUNTER_OFFER")
        assertThat(decided.get("timeline").items().map { it.path("title").asString("") }).contains("Вы ответили на запрос банка")
    }

    @Test
    fun `оформление — подпись паролем от кабинета, выдача через АБС, график платежей`() {
        val token = token("demo-coffee")
        val id = prepare(token, 1_000_000, 9_600_000)
        awaitStatus(token, id, "APPROVED")
        call(token, "POST", "/client/applications/$id/offer/accept", headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()))

        // Неверный пароль — подпись не создаётся
        val wrong = runCatching {
            call(token, "POST", "/client/applications/$id/sign", """{"password":"wrong"}""",
                mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        }
        assertThat(wrong.exceptionOrNull()?.message).contains("422")

        val signed = call(token, "POST", "/client/applications/$id/sign", """{"password":"demo1234"}""",
            mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        assertThat(signed.get("status").asString()).isIn("SIGNED", "ISSUED")
        assertThat(signed.get("contract").get("documentHash").asString()).hasSize(64)

        val issued = awaitStatus(token, id, "ISSUED")
        val contract = issued.get("contract")
        assertThat(contract.get("loanAccount").asString()).startsWith("45406")
        assertThat(contract.get("schedule").size()).isEqualTo(24)
        assertThat(issued.get("stage").get("title").asString()).isEqualTo("Кредит выдан")
    }

    @Test
    fun `ручное рассмотрение — аналитик берёт заявку и одобряет, клиент видит решение`() {
        val client = token("demo-metal")
        val draft = call(client, "POST", "/client/applications",
            """{"productCode":"INVESTMENT","amount":20000000,"termMonths":60,"purpose":"EQUIPMENT"}""")
        val id = draft.get("id").asString()
        call(client, "PATCH", "/client/applications/$id",
            """{"bkiConsent":true,"form":{"finance":{"annualRevenue":31000000,"netProfit":2500000,"monthlyLoanPayments":0},
               "collateral":{"type":"EQUIPMENT","value":22000000},"confirmations":{"dataAccurate":true}}}""",
            mapOf("If-Match" to draft.get("version").asLong().toString()))
        call(client, "POST", "/client/applications/$id/submit", headers = mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        awaitStatus(client, id, "MANUAL_REVIEW")

        val analyst = token("analyst")
        val queue = call(analyst, "GET", "/bank/applications?group=REVIEW")
        val item = queue.get("items").items().first { it.get("id").asString() == id }
        assertThat(item.get("flags").items().map { it.asString() }).contains("Сумма выше авто-лимита")

        val dossier = call(analyst, "POST", "/bank/applications/$id/assign")
        assertThat(dossier.get("application").get("assignee").asString()).isEqualTo("Аналитикова Мария Викторовна")
        assertThat(dossier.get("scoring").get("factors").size()).isGreaterThan(5)
        assertThat(dossier.get("recommendedOffer").get("amount").decimalValue()).isEqualByComparingTo("20000000")
        assertThat(dossier.get("sources").size()).isEqualTo(5)

        call(analyst, "POST", "/bank/applications/$id/decision",
            """{"outcome":"APPROVED","clientMessage":"Одобрено: залог покрывает сумму, нагрузка комфортная","comment":"Проверил залог"}""",
            mapOf("Idempotency-Key" to UUID.randomUUID().toString()))
        val app = awaitStatus(client, id, "APPROVED")
        assertThat(app.get("decision").get("message").asString()).isEqualTo("Одобрено: залог покрывает сумму, нагрузка комфортная")
        assertThat(app.get("offer").get("amount").decimalValue()).isEqualByComparingTo("20000000")
    }

    @Test
    fun `лента подобрана под клиента и объясняет почему`() {
        val token = token("demo-coffee")
        val feed = call(token, "GET", "/client/feed")
        val cards = feed.get("cards").items()
        val industry = cards.firstOrNull { it.get("title").asString().startsWith("Кофейням") }
        assertThat(industry).isNotNull
        assertThat(industry!!.get("why").items().joinToString { it.asString() }).contains("Для вашей отрасли")
        assertThat(feed.get("profile").get("segments").items().map { it.asString() }).contains("ИП")
        assertThat(cards.none { it.get("title").asString().startsWith("Строительным") }).isTrue()
    }
}
