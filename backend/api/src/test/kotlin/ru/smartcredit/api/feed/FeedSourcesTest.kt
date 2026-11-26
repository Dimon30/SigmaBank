package ru.smartcredit.api.feed

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import java.math.BigDecimal
import java.util.UUID

class FeedSourcesTest : ApiTest() {
    @Autowired private lateinit var sourceResults: SourceResultRepository
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    @Transactional
    fun `лента использует частичный ответ заявки и обращается к общему контексту только когда оба источника пусты`() {
        val token = tokenFor("demo-metal")
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        val id = UUID.fromString(mapper.readTree(response.contentAsString).get("id").asString())
        // Временная дата делает эту заявку последней среди общих демо-фикстур; тест откатывает изменения.
        jdbc.sql("update applications set status = 'SUBMITTED', updated_at = '2099-01-01T00:00:00Z' where id = :id")
            .param("id", id).update()
        val malformed = mapOf("unrelated" to true)
        sourceResults.saveSource(id, SourceCode.PB, "UNAVAILABLE", malformed, 1, "Нет ответа")
        sourceResults.saveSource(id, SourceCode.ABS, "OK",
            TurnoverData("0199100220", true, 12, BigDecimal("7000000"), null), 1, null)

        assertThat(segments(token)).contains("Клиент банка")
            .doesNotContain("Микропредприятие", "Малое предприятие", "Среднее предприятие")

        sourceResults.saveSource(id, SourceCode.PB, "OK", TaxpayerData("0199100220", 2025, 10, listOf("УСН"),
            null, null, BigDecimal.ZERO, BigDecimal.ZERO, 0, false, false, false, "SMALL"), 1, null)
        sourceResults.saveSource(id, SourceCode.ABS, "UNAVAILABLE", malformed, 1, "Нет ответа")

        assertThat(segments(token)).contains("Малое предприятие").doesNotContain("Клиент банка", "Микропредприятие")

        sourceResults.saveSource(id, SourceCode.PB, "UNAVAILABLE", malformed, 1, "Нет ответа")

        assertThat(segments(token)).contains("Микропредприятие").doesNotContain("Малое предприятие", "Клиент банка")
    }

    private fun segments(token: String): List<String> {
        val response = mvc.get("/api/v1/client/feed") {
            header("Authorization", "Bearer $token")
        }.andExpect { status { isOk() } }.andReturn().response
        val array = mapper.readTree(response.contentAsString).get("profile").get("segments")
        return (0 until array.size()).map { array.get(it).asString() }
    }
}
