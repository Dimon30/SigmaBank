package ru.smartcredit.api.assistant

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import java.util.UUID

class ClientAssistantApiTest : ApiTest() {
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var query: ApplicationQueryService
    @Test
    fun `предложение видит только клиент а подтверждение использует актуальную версию`() {
        val client = tokenFor("demo-coffee")
        val agent = tokenFor("demo-agent")
        val other = tokenFor("demo-metal")
        val created = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        val draft = apiJson(created.contentAsString)
        assertThat(mapper.readTree(created.contentAsString).at("/details/lifecycle/canUseAssistant").asBoolean()).isTrue()
        val id = draft.get("id").asString()
        val app = applications.findById(UUID.fromString(id))!!
        val colleague = CurrentUser(UUID.randomUUID(), Role.CLIENT, app.companyId, "Коллега заявителя")
        assertThat(query.view(colleague, app.id).details.lifecycle.canUseAssistant).isFalse()
        val version = draft.get("version").asLong()
        val path = "/api/v1/client/applications/$id"
        val request = """{"text":"Нужно 2 млн на станок на 12 месяцев"}"""

        fun preview(token: String) = mvc.post("$path/assistant/proposal") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = request
        }
        preview(agent).andExpect { status { isForbidden() } }
        preview(other).andExpect { status { isNotFound() } }
        mvc.post("/api/v1/sales/applications/$id/assistant/proposal") {
            header("Authorization", "Bearer $agent")
            contentType = MediaType.APPLICATION_JSON
            content = request
        }.andExpect { status { isNotFound() } }
        val proposal = mapper.readTree(preview(client).andExpect { status { isOk() } }.andReturn().response.contentAsString)
        assertThat(proposal.get("version").asLong()).isEqualTo(version)
        val changes = proposal.get("changes").toList().associate { it.get("field").asString() to it.get("after").asString() }
        assertThat(changes["amount"]).isEqualTo("2000000")
        val before = apiJson(mvc.get(path) { header("Authorization", "Bearer $client") }.andReturn().response.contentAsString)
        assertThat(before.get("amount").isNull).isTrue()
        assertThat(before.get("version").asLong()).isEqualTo(version)

        fun confirm(token: String) = mvc.patch(path) {
            header("Authorization", "Bearer $token")
            header("If-Match", version.toString())
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(mapOf("amount" to changes.getValue("amount").toBigDecimal(),
                "termMonths" to changes.getValue("termMonths").toInt(), "purposeDescription" to changes.getValue("purposeDescription")))
        }
        confirm(agent).andExpect { status { isForbidden() } }
        val saved = apiJson(confirm(client).andExpect { status { isOk() } }.andReturn().response.contentAsString)
        assertThat(saved.get("amount").asLong()).isEqualTo(2000000L)
        assertThat(saved.get("version").asLong()).isEqualTo(version + 1)
        confirm(client).andExpect { status { isConflict() } }
    }
}
