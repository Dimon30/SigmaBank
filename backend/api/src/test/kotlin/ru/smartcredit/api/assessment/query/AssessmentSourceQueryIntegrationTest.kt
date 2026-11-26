package ru.smartcredit.api.assessment.query

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.post
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import java.math.BigDecimal
import java.util.UUID

class AssessmentSourceQueryIntegrationTest : ApiTest() {
    @Autowired private lateinit var sourceResults: SourceResultRepository
    @Autowired private lateinit var sources: AssessmentSourceQueryService
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    @Test
    fun `снимки изолированы по заявке а повторное чтение видит обновлённый ответ источника`() {
        val first = draft()
        val second = draft()
        assertThat(sources.read(first).states).isEmpty()
        assertThat(sources.read(first).bkiAvailable).isFalse()
        sourceResults.saveSource(first, SourceCode.GIRBO, "OK", statements("14000000"), 12, null)
        sourceResults.saveSource(second, SourceCode.GIRBO, "OK", statements("28000000"), 25, null)
        val snapshot = sources.read(first)

        sourceResults.saveSource(first, SourceCode.GIRBO, "UNAVAILABLE", null, 90, "Источник не ответил")
        sourceResults.saveSource(first, SourceCode.BKI, "NOT_FOUND", null, 3, "Нет кредитной истории")

        assertThat(snapshot.statements!!.revenue).isEqualByComparingTo("14000000")
        assertThat(sources.read(second).statements!!.revenue).isEqualByComparingTo("28000000")
        val updated = sources.read(first)
        assertThat(updated.statements).isNull()
        assertThat(updated.bkiAvailable).isTrue()
        assertThat(updated.creditReport).isNull()
        assertThat(updated.states.map { it.source }).containsExactly(SourceCode.GIRBO, SourceCode.BKI)
        val unavailable = updated.states.first()
        assertThat(unavailable.status).isEqualTo("UNAVAILABLE")
        assertThat(unavailable.latencyMs).isEqualTo(90)
        assertThat(unavailable.error).isEqualTo("Источник не ответил")
        assertThat(unavailable.createdAt).isNotNull()
    }

    @Test
    fun `чтение участвует в транзакции вызывающего сценария и после отката видит прежние данные`() {
        val id = draft()
        sourceResults.saveSource(id, SourceCode.GIRBO, "OK", statements("14000000"), 1, null)

        assertThatThrownBy {
            TransactionTemplate(transactionManager).executeWithoutResult {
                sourceResults.saveSource(id, SourceCode.GIRBO, "OK", statements("42000000"), 2, null)
                assertThat(sources.read(id).statements!!.revenue).isEqualByComparingTo("42000000")
                throw IllegalStateException("сценарий не завершился")
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("сценарий не завершился")

        assertThat(sources.read(id).statements!!.revenue).isEqualByComparingTo("14000000")
    }

    private fun draft(): UUID {
        val token = tokenFor("demo-coffee")
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        return UUID.fromString(mapper.readTree(response.contentAsString).get("id").asString())
    }

    private fun statements(revenue: String) = StatementsData("0199100220", 2025,
        emptyMap(), mapOf("2110" to BigDecimal(revenue)))
}
