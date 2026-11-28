package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.application.EventRepository
import java.util.UUID

/** Проверки проходят через HTTP и настоящий фильтр безопасности. */
class AccessIsolationTest : ApiTest() {
    @Autowired private lateinit var events: EventRepository

    @Test fun `чужая заявка недоступна для чтения изменений отправки и отзыва без изменения истории`() {
        val owner = tokenFor("demo-coffee")
        val stranger = tokenFor("demo-metal")
        val created = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $owner"); contentType = MediaType.APPLICATION_JSON; content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        val id = UUID.fromString(apiJson(created.contentAsString).get("id").asString())
        val history = events.listByApplication(id)
        mvc.get("/api/v1/client/applications/$id") { header("Authorization", "Bearer $stranger") }
            .andExpect { status { isNotFound() } }
        mvc.patch("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $stranger"); header("If-Match", "0")
            contentType = MediaType.APPLICATION_JSON; content = """{"amount":12345}"""
        }.andExpect { status { isNotFound() } }
        for (command in listOf("submit", "cancel", "offer/accept", "offer/decline", "info-response", "sign")) {
            mvc.post("/api/v1/client/applications/$id/$command") {
                header("Authorization", "Bearer $stranger"); header("Idempotency-Key", UUID.randomUUID().toString())
                contentType = MediaType.APPLICATION_JSON
                content = if (command == "sign") """{"password":"demo1234"}""" else """{"answer":"Ответ"}"""
            }.andExpect { status { isNotFound() } }
        }
        assertThat(events.listByApplication(id)).isEqualTo(history)
        val after = apiJson(mvc.get("/api/v1/client/applications/$id") { header("Authorization", "Bearer $owner") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString)
        assertThat(after.get("version").asLong()).isZero()
        assertThat(after.get("amount").isNull).isTrue()
    }

    @Test fun `границы ролей и отсутствие авторизации проверяются до выполнения команд`() {
        val id = UUID.randomUUID()
        val privatePaths = listOf("/api/v1/client/applications/$id", "/api/v1/bank/applications/$id", "/api/v1/events/stream")
        for (path in privatePaths) mvc.get(path).andExpect {
            status { isUnauthorized() }; jsonPath("$.code") { exists() }; jsonPath("$.message") { exists() }
        }
        val client = tokenFor("demo-coffee")
        for (path in listOf("/api/v1/bank/applications", "/api/v1/bank/applications/$id", "/api/v1/bank/dashboard")) {
            mvc.get(path) { header("Authorization", "Bearer $client") }.andExpect { status { isForbidden() } }
        }
        for (login in listOf("analyst", "head")) {
            val token = tokenFor(login)
            mvc.get("/api/v1/client/applications") { header("Authorization", "Bearer $token") }.andExpect { status { isForbidden() } }
            mvc.post("/api/v1/client/applications") {
                header("Authorization", "Bearer $token"); contentType = MediaType.APPLICATION_JSON; content = "{}"
            }.andExpect { status { isForbidden() } }
        }
    }
}
