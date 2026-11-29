package ru.smartcredit.api.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.http.client.MockClientHttpResponse
import org.springframework.web.client.RestClient
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.registry.CompanyRegistry
import ru.smartcredit.fns.TaxpayerId
import tools.jackson.databind.json.JsonMapper

class KontragentProRegistryResponseTest {
    private val json = JsonMapper()

    @Test
    fun `unknown status or incomplete payload is a source error and never means the business does not exist`() {
        val inn = TaxpayerId.completeCompany("770610101")
        val company = mapOf("inn" to inn, "name" to mapOf("full" to "Тест"), "registration_date" to "2020-01-02",
            "ogrn" to "1200110002740", "status" to "active")
        for (payload in listOf(company - "ogrn", company - "status", company + ("status" to "unknown"))) {
            val error = assertThrows<SourceDataException> { client(json.writeValueAsString(payload)).extract(inn) }
            assertThat(error).isExactlyInstanceOf(SourceDataException::class.java)
        }
    }

    @Test
    fun `individual entrepreneur missing registry flags or registration number differs from explicit absence`() {
        val inn = TaxpayerId.completeEntrepreneur("7706100102")
        fun parse(vararg fields: Pair<String, Any>) = client(json.writeValueAsString(mapOf("inn" to inn, *fields))).extract(inn)
        val found = "egrip" to mapOf("found" to true)
        val entrepreneur = "is_entrepreneur" to true
        for (fields in listOf(arrayOf(found), arrayOf(entrepreneur), arrayOf(entrepreneur, found))) {
            assertThat(assertThrows<SourceDataException> { parse(*fields) }).isExactlyInstanceOf(SourceDataException::class.java)
        }
        assertThrows<RegistryNotFoundException> { parse("is_entrepreneur" to false) }
        assertThrows<RegistryNotFoundException> { parse(entrepreneur, "egrip" to mapOf("found" to false)) }
        assertThrows<RegistryNotFoundException> { client("{}", HttpStatus.NOT_FOUND).extract(inn) }
    }

    @Test
    fun `XML registry explicit 404 is absence and other upstream errors are retryable`() {
        val inn = TaxpayerId.completeCompany("019910101")
        for ((response, code) in listOf(HttpStatus.NOT_FOUND to "REGISTRY_NOT_FOUND",
            HttpStatus.BAD_REQUEST to "REGISTRY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE to "REGISTRY_UNAVAILABLE")) {
            val http = IntegrationHttp(AppProperties(), responseBuilder("", response))
            val registry = CompanyRegistry(RegistryClient(http, client("{}", HttpStatus.SERVICE_UNAVAILABLE)))
            assertThat(assertThrows<ApiException> { registry.recentExtract(inn) }.code).isEqualTo(code)
        }
    }

    private fun client(body: String, status: HttpStatus = HttpStatus.OK): KontragentProRegistryClient {
        val props = AppProperties(integrations = AppProperties.Integrations(kontragentProApiKey = "test"))
        return KontragentProRegistryClient(props, responseBuilder(body, status))
    }

    private fun responseBuilder(body: String, status: HttpStatus): RestClient.Builder =
        RestClient.builder().requestInterceptor { _, _, _ ->
            MockClientHttpResponse(body.toByteArray(), status).apply { headers.contentType = MediaType.APPLICATION_JSON }
        }
}
