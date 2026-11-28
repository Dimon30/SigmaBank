package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import java.util.UUID

class ApplicationFlowTest : ApiTest() {

    @Autowired
    private lateinit var jdbc: JdbcClient

    private fun createDraft(token: String): Pair<String, Long> {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1500000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val node = apiJson(body)
        return node.get("id").asString() to node.get("version").asLong()
    }

    @Test
    fun `повторное создание с тем же ключом возвращает исходный черновик`() {
        val token = tokenFor("demo-coffee")
        val key = UUID.randomUUID().toString()
        val body = """{"productCode":"EXPRESS","amount":1500000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        fun create() = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString

        val firstId = apiJson(create()).get("id").asString()
        val replayedId = apiJson(create()).get("id").asString()
        assertThat(replayedId).isEqualTo(firstId)
        val events = jdbc.sql("select count(*) from application_events where application_id = :id and type = 'DRAFT_CREATED'")
            .param("id", UUID.fromString(firstId)).query(Long::class.java).single()
        assertThat(events).isEqualTo(1)
    }

    @Test
    fun `ключ создания нельзя повторно использовать для другого тела`() {
        val token = tokenFor("demo-coffee")
        val key = UUID.randomUUID().toString()
        mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1500000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }
        mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":2500000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isConflict() }; jsonPath("$.code") { value("IDEMPOTENCY_KEY_REUSED") } }
    }

    @Test
    fun `сквозной путь черновика — автосохранение, проверка полноты, отправка, отзыв`() {
        val token = tokenFor("demo-coffee")
        val (id, version) = createDraft(token)

        // Устаревшая версия — конфликт, данные не теряются молча
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", (version + 5).toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"form":{"finance":{"annualRevenue":9600000}}}"""
        }.andExpect { status { isConflict() }; jsonPath("$.code") { value("VERSION_CONFLICT") } }

        // Неполная заявка не отправляется, ответ перечисляет поля
        mvc.post("/api/v1/client/applications/$id/submit") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
        }.andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.code") { value("INCOMPLETE_APPLICATION") }
            jsonPath("$.details[?(@.field == 'bkiConsent')]") { exists() }
        }

        // Автосохранение с правильной версией
        val saved = mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", version.toString())
            contentType = MediaType.APPLICATION_JSON
            content = """
                {"bkiConsent":true,
                 "form":{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
                         "confirmations":{"dataAccurate":true}}}
            """.trimIndent()
        }.andExpect {
            status { isOk() }
            jsonPath("$.details.lifecycle.version") { value(version + 1) }
            jsonPath("$.details.form.form.finance.annualRevenue") { value(9600000) }
            jsonPath("$.terms.estimate.monthlyPayment") { exists() }
        }.andReturn().response.contentAsString
        assertThat(apiJson(saved).get("bkiConsent").asBoolean()).isTrue()

        // Отправка идемпотентна: повтор с тем же ключом не создаёт второго события
        val key = UUID.randomUUID().toString()
        repeat(2) {
            mvc.post("/api/v1/client/applications/$id/submit") {
                header("Authorization", "Bearer $token")
                header("Idempotency-Key", key)
            }.andExpect {
                status { isOk() }
                jsonPath("$.details.identity.status") { value("SUBMITTED") }
                jsonPath("$.details.lifecycle.stage.title") { value("Проверяем данные") }
            }
        }
        val submittedEvents = jdbc.sql("select count(*) from application_events where application_id = :id and type = 'SUBMITTED'")
            .param("id", UUID.fromString(id)).query(Long::class.java).single()
        assertThat(submittedEvents).isEqualTo(1)

        // После отправки черновик не редактируется
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", "100")
            contentType = MediaType.APPLICATION_JSON
            content = """{"amount":2000000}"""
        }.andExpect { status { isConflict() }; jsonPath("$.code") { value("NOT_EDITABLE") } }

        mvc.post("/api/v1/client/applications/$id/cancel") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.details.identity.status") { value("CANCELLED") }
            jsonPath("$.timeline.length()") { value(3) }
        }
    }

    @Test
    fun `очищенная сумма сохраняется и блокирует отправку, остальные правки её не восстанавливают`() {
        val token = tokenFor("demo-coffee")
        val (id, version) = createDraft(token)
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", version.toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"clearAmount":true}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.details.form.amount") { doesNotExist() }
            jsonPath("$.terms.estimate") { doesNotExist() }
        }
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", (version + 1).toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"purposeDescription":"Покупка сырья"}"""
        }.andExpect { status { isOk() }; jsonPath("$.details.form.amount") { doesNotExist() } }
        mvc.post("/api/v1/client/applications/$id/submit") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", UUID.randomUUID().toString())
        }.andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.details[?(@.field == 'amount')]") { exists() }
        }
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
            header("If-Match", (version + 2).toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"amount":2000000}"""
        }.andExpect { status { isOk() }; jsonPath("$.details.form.amount") { value(2000000) } }
    }

    @Test
    fun `клиент не видит заявки чужой компании`() {
        val (id, _) = createDraft(tokenFor("demo-metal"))
        mvc.get("/api/v1/client/applications/$id") { header("Authorization", "Bearer ${tokenFor("demo-trans")}") }
            .andExpect { status { isNotFound() } }
    }

    @Test
    fun `таблица переходов — из финальных статусов выхода нет, клиент не принимает решений за банк`() {
        ApplicationStatus.entries.filter { it.terminal }.forEach { assertThat(Transitions.targets(it)).isEmpty() }
        assertThat(Transitions.allowed(ApplicationStatus.MANUAL_REVIEW, ApplicationStatus.APPROVED, ActorType.CLIENT)).isFalse()
        assertThat(Transitions.allowed(ApplicationStatus.MANUAL_REVIEW, ApplicationStatus.APPROVED, ActorType.EMPLOYEE)).isTrue()
        assertThat(Transitions.allowed(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED, ActorType.EMPLOYEE)).isFalse()
    }

    @Test
    fun `из любого нефинального статуса достижим финальный`() {
        ApplicationStatus.entries.filterNot { it.terminal }.forEach { start ->
            val seen = mutableSetOf(start)
            val queue = ArrayDeque(listOf(start))
            while (queue.isNotEmpty()) {
                Transitions.targets(queue.removeFirst()).filter(seen::add).forEach(queue::addLast)
            }
            assertThat(seen.any { it.terminal }).describedAs("из $start").isTrue()
        }
    }

    @Test
    fun `журнал событий нельзя изменить`() {
        val (id, _) = createDraft(tokenFor("demo-soft"))
        assertThatThrownBy {
            jdbc.sql("update application_events set type = 'X' where application_id = :id").param("id", UUID.fromString(id)).update()
        }.hasMessageContaining("журнал только для добавления")
    }
}
