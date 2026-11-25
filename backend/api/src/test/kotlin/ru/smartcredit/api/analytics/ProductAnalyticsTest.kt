package ru.smartcredit.api.analytics

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import java.util.UUID

@Transactional
class ProductAnalyticsTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient

    @ParameterizedTest
    @CsvSource(
        "false,CREDIT_OPENED,null", "false,RECOMMENDATIONS_VIEWED,null", "true,DRAFT_OPENED,null",
        "true,FORM_VALIDATION_FAILED,null", "true,FORM_STEP_VIEWED,terms", "true,FORM_STEP_VIEWED,finance",
        "true,FORM_STEP_VIEWED,collateral", "true,FORM_STEP_VIEWED,review", "true,OFFER_DECLINE_REASON,amount",
        "true,OFFER_DECLINE_REASON,rate", "true,OFFER_DECLINE_REASON,term", "true,OFFER_DECLINE_REASON,no_need",
        "true,OFFER_DECLINE_REASON,other", nullValues = ["null"],
    )
    fun `допустимые типы и шаги сохраняются в правильном контексте`(scoped: Boolean, type: String, step: String?) {
        val token = tokenFor("demo-coffee")
        val id = if (scoped) draft(token) else null
        if (type == "OFFER_DECLINE_REASON") jdbc.sql("update applications set status='DECLINED' where id=:id").param("id", id).update()
        val before = count()
        mvc.post(path(id)) {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(ProductEventRequest(type, step))
        }.andExpect { status { isNoContent() } }
        assertThat(count()).isEqualTo(before + 1)
        val saved = jdbc.sql("select event_type,step,application_id from product_events order by id desc limit 1")
            .query { rs, _ -> Triple(rs.getString("event_type"), rs.getString("step"), rs.getObject("application_id", UUID::class.java)) }.single()
        assertThat(saved).isEqualTo(Triple(type, step, id))
    }

    @ParameterizedTest
    @CsvSource(
        "false,UNKNOWN,null", "false,CREDIT_OPENED,terms", "true,CREDIT_OPENED,null",
        "true,RECOMMENDATIONS_VIEWED,null", "false,DRAFT_OPENED,null", "false,FORM_VALIDATION_FAILED,null",
        "false,FORM_STEP_VIEWED,terms", "true,FORM_STEP_VIEWED,null", "true,FORM_STEP_VIEWED,amount",
        "true,FORM_STEP_VIEWED,unknown", "true,DRAFT_OPENED,terms", "false,OFFER_DECLINE_REASON,rate",
        "true,OFFER_DECLINE_REASON,null", "true,OFFER_DECLINE_REASON,review", nullValues = ["null"],
    )
    fun `недопустимые комбинации не создают аналитические события`(scoped: Boolean, type: String, step: String?) {
        val token = tokenFor("demo-coffee")
        val id = if (scoped) draft(token) else null
        val before = count()
        mvc.post(path(id)) {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(ProductEventRequest(type, step))
        }.andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PRODUCT_EVENT") } }
        assertThat(count()).isEqualTo(before)
    }

    @Test
    fun `чужая и отсутствующая заявки скрыты а причина отказа требует отклонённого предложения`() {
        val owner = tokenFor("demo-coffee")
        val stranger = tokenFor("demo-metal")
        val id = draft(owner)
        val before = count()
        for ((token, target) in listOf(stranger to id, owner to UUID.randomUUID())) {
            mvc.post(path(target)) {
                header("Authorization", "Bearer $token")
                contentType = MediaType.APPLICATION_JSON
                content = """{"type":"DRAFT_OPENED"}"""
            }.andExpect { status { isNotFound() } }
        }
        mvc.post(path(id)) {
            header("Authorization", "Bearer $owner")
            contentType = MediaType.APPLICATION_JSON
            content = """{"type":"OFFER_DECLINE_REASON","step":"rate"}"""
        }.andExpect { status { isConflict() }; jsonPath("$.code") { value("OFFER_NOT_DECLINED") } }
        assertThat(count()).isEqualTo(before)
    }

    private fun count(): Long = jdbc.sql("select count(*) from product_events").query(Long::class.java).single()
    private fun path(id: UUID?): String = id?.let { "/api/v1/client/analytics/applications/$it/events" } ?: "/api/v1/client/analytics/events"
    private fun draft(token: String): UUID {
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        return UUID.fromString(mapper.readTree(response.contentAsString).get("id").asString())
    }
}
