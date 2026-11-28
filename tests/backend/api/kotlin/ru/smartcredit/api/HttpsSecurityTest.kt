package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.get

/** Production enables HTTPS enforcement, so this context must start with that setting enabled. */
@SpringBootTest(properties = ["app.require-https=true"])
class HttpsSecurityTest : ApiTest() {
    @Test
    fun `HTTP redirects to HTTPS with the original path and query`() {
        mvc.get("/api/v1/system/info?probe=deployment") {
            secure = false
        }.andExpect {
            status { isFound() }
            header { string("Location", "https://localhost/api/v1/system/info?probe=deployment") }
        }
    }

    @Test
    fun `HTTPS reaches the API without a redirect`() {
        mvc.get("https://localhost/api/v1/system/info") {
            secure = true
        }.andExpect {
            status { isOk() }
            jsonPath("$.schemaVersion") { exists() }
        }
    }

    @Test
    fun `HTTPS forwarded by the trusted proxy reaches the API without a redirect`() {
        mvc.get("/api/v1/system/info") {
            header("X-Forwarded-Proto", "https")
            header("X-Forwarded-Host", "89.223.68.187:8444")
        }.andExpect {
            status { isOk() }
            jsonPath("$.schemaVersion") { exists() }
        }
    }
}
