package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.util.UUID

/** New private operations enter the security matrix through the running OpenAPI document. */
class ApiEndpointSecurityTest : ApiTest() {
    @TestFactory
    fun `every documented private operation enforces authentication and role boundaries`(): List<DynamicTest> {
        val spec = mapper.readTree(mvc.get("/v3/api-docs").andReturn().response.contentAsByteArray)
        val client = tokenFor("demo-coffee")
        val employee = tokenFor("analyst")
        val cases = mutableListOf<DynamicTest>()
        for ((path, item) in spec.path("paths").properties()) {
            val url = path.replace(Regex("\\{[^}]+}"), UUID.randomUUID().toString())
            if (!path.startsWith("/api/v1/client/") && !path.startsWith("/api/v1/bank/") &&
                !path.startsWith("/api/v1/events/") && path != "/api/v1/auth/me") continue
            for ((verb, _) in item.properties()) {
                if (verb !in setOf("get", "post", "put", "patch", "delete")) continue
                val method = HttpMethod.valueOf(verb.uppercase())
                cases += DynamicTest.dynamicTest("$verb $path rejects missing credentials") {
                    val response = mvc.perform(request(method, url).contentType(MediaType.APPLICATION_JSON).content("{}"))
                        .andReturn().response
                    assertThat(response.status).isEqualTo(401)
                    assertThat(mapper.readTree(response.contentAsString).path("code").asString()).isEqualTo("UNAUTHORIZED")
                }
                val wrongRole = when {
                    path.startsWith("/api/v1/client/") -> employee
                    path.startsWith("/api/v1/bank/") -> client
                    else -> null
                }
                if (wrongRole != null) cases += DynamicTest.dynamicTest("$verb $path rejects another audience") {
                    val response = mvc.perform(request(method, url).header("Authorization", "Bearer $wrongRole")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().response
                    assertThat(response.status).isEqualTo(403)
                    assertThat(mapper.readTree(response.contentAsString).path("code").asString()).isEqualTo("FORBIDDEN")
                }
            }
        }
        assertThat(cases.size).isGreaterThan(30)
        return cases
    }
}
