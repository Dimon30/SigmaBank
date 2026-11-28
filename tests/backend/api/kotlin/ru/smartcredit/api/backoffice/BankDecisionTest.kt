package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import java.util.UUID

class BankDecisionTest : ApiTest() {
    @Autowired
    private lateinit var jdbc: JdbcClient

    @Test
    fun `отказ по лимиту не занимает ключ а повтор успешного решения не создаёт дубликат`() {
        val id = applicationInReview()
        val analyst = tokenFor("analyst")
        val key = UUID.randomUUID().toString()

        mvc.post("/api/v1/bank/applications/$id/decision") {
            header("Authorization", "Bearer $analyst")
            header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = """{"outcome":"APPROVED","clientMessage":"Одобрено"}"""
        }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ABOVE_ANALYST_LIMIT") }
        }
        assertThat(jdbc.sql("select count(*) from idempotency_keys where key = :key")
            .param("key", key).query(Long::class.java).single()).isZero()
        assertThat(decisionCount(id)).isZero()

        fun approve(amount: Long) = mvc.post("/api/v1/bank/applications/$id/decision") {
            header("Authorization", "Bearer $analyst")
            header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = """{"outcome":"APPROVED","amount":$amount,"clientMessage":"Одобрено"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.context.application.details.status") { value("APPROVED") }
        }.andReturn().response.contentAsString

        val first = apiJson(approve(30_000_000))
        val repeated = apiJson(approve(29_000_000))
        assertThat(first.get("offer").get("amount").decimalValue()).isEqualByComparingTo("30000000")
        assertThat(repeated.get("offer").get("amount").decimalValue()).isEqualByComparingTo("30000000")
        assertThat(decisionCount(id)).isEqualTo(1)
    }

    @Test
    fun `руководитель может одобрить сумму выше лимита аналитика`() {
        val id = applicationInReview()
        val head = tokenFor("head")

        val body = mvc.post("/api/v1/bank/applications/$id/decision") {
            header("Authorization", "Bearer $head")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"outcome":"APPROVED","clientMessage":"Одобрено руководителем"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.context.application.details.status") { value("APPROVED") }
        }.andReturn().response.contentAsString

        val dossier = apiJson(body)
        assertThat(dossier.get("offer").get("amount").decimalValue()).isEqualByComparingTo("31000000")
        assertThat(dossier.get("actions").get("decisionLimit").isNull).isTrue()
    }

    @Test
    fun `при отказе условия предложения не проверяются и предложение не создаётся`() {
        val id = applicationInReview()
        val analyst = tokenFor("analyst")
        mvc.post("/api/v1/bank/applications/$id/decision") {
            header("Authorization", "Bearer $analyst")
            header("Idempotency-Key", UUID.randomUUID().toString())
            contentType = MediaType.APPLICATION_JSON
            content = """{"outcome":"REJECTED","amount":999999999,"termMonths":0,"rate":0,"clientMessage":"Отказ по результатам проверки"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.context.application.details.status") { value("REJECTED") }
            jsonPath("$.credit.assessment.offer") { doesNotExist() }
        }
        assertThat(decisionCount(id)).isEqualTo(1)
        assertThat(jdbc.sql("select count(*) from offers where application_id = :id")
            .param("id", id).query(Long::class.java).single()).isZero()
    }

    @Test
    fun `запрос информации сохраняет очищенные данные и возвращает новое состояние досье`() {
        val id = applicationInReview()
        val analyst = tokenFor("analyst")

        mvc.post("/api/v1/bank/applications/$id/info-request") {
            header("Authorization", "Bearer $analyst")
            contentType = MediaType.APPLICATION_JSON
            content = """{"question":"  ","requiredDocuments":[]}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("NO_QUESTION") }
        }
        assertThat(jdbc.sql("select count(*) from info_requests where application_id = :id")
            .param("id", id).query(Long::class.java).single()).isZero()

        mvc.post("/api/v1/bank/applications/$id/info-request") {
            header("Authorization", "Bearer $analyst")
            contentType = MediaType.APPLICATION_JSON
            content = """{"question":"  Пришлите отчётность  ","requiredDocuments":["","ОФР","  "]}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.context.application.details.status") { value("INFO_REQUESTED") }
            jsonPath("$.credit.assessment.infoRequest.question") { value("Пришлите отчётность") }
            jsonPath("$.credit.assessment.infoRequest.requiredDocuments.length()") { value(1) }
            jsonPath("$.credit.assessment.infoRequest.requiredDocuments[0]") { value("ОФР") }
            jsonPath("$.credit.assessment.infoRequest.requestedBy") { value("Специалист") }
        }
    }

    /** Готовим ручное рассмотрение без запуска конвейера: проверяем именно команды сотрудника. */
    private fun applicationInReview(): UUID {
        val client = tokenFor("demo-metal")
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"INVESTMENT","amount":31000000,"termMonths":60,"purpose":"EQUIPMENT"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(apiJson(body).get("id").asString())
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now(), assignee_id = (select id from users where login = 'analyst') where id = :id")
            .param("id", id).update()
        return id
    }

    private fun decisionCount(id: UUID): Long =
        jdbc.sql("select count(*) from decisions where application_id = :id")
            .param("id", id).query(Long::class.java).single()
}
