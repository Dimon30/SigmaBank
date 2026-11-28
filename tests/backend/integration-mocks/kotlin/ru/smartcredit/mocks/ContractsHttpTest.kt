package ru.smartcredit.mocks

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import org.assertj.core.api.Assertions.assertThat
import java.util.UUID

@SpringBootTest(properties = ["mocks.latency-ms=0"])
@AutoConfigureMockMvc
class ContractsHttpTest(@Autowired private val mvc: MockMvc, @Autowired private val json: JsonMapper) {
    private fun sameResponse(expected: String, actual: String, timestamp: String) {
        val first = json.readTree(expected)
        val second = json.readTree(actual)
        assertThat(first.properties().filter { it.key != timestamp }.associate { it.key to it.value })
            .isEqualTo(second.properties().filter { it.key != timestamp }.associate { it.key to it.value })
        assertThat(java.time.OffsetDateTime.parse(second.path(timestamp).asString()).toInstant())
            .isEqualTo(java.time.OffsetDateTime.parse(first.path(timestamp).asString()).toInstant())
    }
    @Test fun `signing persists result and operation lookup returns the same signature`() {
        val operation = UUID.randomUUID().toString()
        val body = """{"documentHash":"${"a".repeat(64)}","documentName":"Договор","signerInn":"019910010109","signerName":"Тест","operationId":"$operation"}"""
        val first = mvc.post("/esign/v1/signatures") { contentType = MediaType.APPLICATION_JSON; content = body }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val second = mvc.post("/esign/v1/signatures") { contentType = MediaType.APPLICATION_JSON; content = body }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val restored = mvc.get("/esign/v1/operations/$operation").andExpect { status { isOk() } }.andReturn().response.contentAsString
        sameResponse(first, second, "signedAt")
        sameResponse(first, restored, "signedAt")
    }
    @ParameterizedTest
    @ValueSource(strings = ["019910010109", "0199100220"])
    fun `disbursement uses account types for individual and legal entity and is idempotent`(inn: String) {
        val operation = UUID.randomUUID().toString()
        val body = """{"contractNumber":"$operation","inn":"$inn","amount":1500000,"termMonths":24,"operationId":"$operation"}"""
        val first = mvc.post("/abs/v1/disbursements") { contentType = MediaType.APPLICATION_JSON; content = body }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val repeated = mvc.post("/abs/v1/disbursements") { contentType = MediaType.APPLICATION_JSON; content = body }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val restored = mvc.get("/abs/v1/operations/$operation").andExpect { status { isOk() } }.andReturn().response.contentAsString
        sameResponse(first, repeated, "disbursedAt")
        sameResponse(first, restored, "disbursedAt")
        val result = json.readTree(first)
        assertThat(result.path("loanAccount").asString()).startsWith(if (inn.length == 12) "45406" else "45206").hasSize(20)
        assertThat(result.path("settlementAccount").asString()).startsWith(if (inn.length == 12) "40802" else "40702").hasSize(20)
        assertThat(result.path("amount").asLong()).isEqualTo(1500000)
    }
    @Test fun `unknown operations and invalid financial requests fail before side effects`() {
        mvc.get("/esign/v1/operations/${UUID.randomUUID()}").andExpect { status { isNotFound() } }
        mvc.get("/abs/v1/operations/${UUID.randomUUID()}").andExpect { status { isNotFound() } }
        mvc.post("/esign/v1/signatures") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"documentHash":"bad","documentName":"Договор","signerInn":"019910010109","signerName":"Тест"}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.code") { value("BAD_HASH") } }
        for (amount in listOf(0, -1)) mvc.post("/abs/v1/disbursements") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"contractNumber":"invalid-$amount","inn":"019910010109","amount":$amount,"termMonths":24}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.code") { value("BAD_AMOUNT") } }
    }
}
