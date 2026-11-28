package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.util.UUID

class ApiViewContractTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `кабинет и досье передают типизированные разделы без внутренних полей`() {
        val client = tokenFor("demo-coffee")
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1000000,"termMonths":24}"""
        }.andExpect { status { isCreated() } }.andReturn().response
        val raw = mapper.readTree(response.contentAsString)
        assertThat(raw.properties().map { it.key }).containsExactlyInAnyOrder("details", "terms", "credit", "documents", "timeline")
        assertThat(raw.get("terms").has("requestedProduct")).isFalse()
        assertThat(raw.get("details").get("identity").get("status").asString()).isEqualTo("DRAFT")
        assertThat(raw.get("details").get("form").get("amount").decimalValue()).isEqualByComparingTo("1000000")
        val id = UUID.fromString(raw.get("details").get("identity").get("id").asString())
        jdbc.sql("update applications set status='MANUAL_REVIEW', submitted_at=now() where id=:id").param("id", id).update()
        val dossier = mapper.readTree(mvc.get("/api/v1/bank/applications/$id") {
            header("Authorization", "Bearer ${tokenFor("analyst")}")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString)
        assertThat(dossier.properties().map { it.key }).containsExactlyInAnyOrder("context", "sourcesSection", "credit", "timeline")
        assertThat(dossier.get("context").get("application").get("details").get("id").asString()).isEqualTo(id.toString())
        assertThat(dossier.get("credit").get("assessment").has("decisions")).isTrue()
        assertThat(dossier.get("sourcesSection").has("states")).isTrue()
    }

    @Test
    fun `OpenAPI описывает сгруппированные ответы`() {
        System.getenv("EXPORT_OPENAPI")?.let { destination ->
            val yaml = mvc.get("/v3/api-docs.yaml").andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
            java.nio.file.Files.write(java.nio.file.Path.of(destination), yaml)
        }
        val bytes = mvc.get("/v3/api-docs").andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        val schemas = mapper.readTree(bytes).get("components").get("schemas")
        assertThat(schemas.get("ApplicationView").get("properties").has("details")).isTrue()
        assertThat(schemas.get("Dossier").get("properties").has("context")).isTrue()
        assertThat(schemas.get("OfferPresentation").get("properties").has("isCounterOffer")).isTrue()
        val recommendation = schemas.get("QueueItem").get("properties").get("recommendation")
        assertThat((0 until recommendation.get("type").size()).map { recommendation.get("type").get(it).asString() }).contains("null")
        assertThat((0 until recommendation.get("enum").size()).any { recommendation.get("enum").get(it).isNull }).isTrue()
        val presentation = mapper.readTree(mapper.writeValueAsString(
            ru.smartcredit.api.application.query.OfferPresentation(true, false, false, false)))
        assertThat(presentation.get("isCounterOffer").asBoolean()).isTrue()
        assertThat(presentation.has("counterOffer")).isFalse()
    }
}
