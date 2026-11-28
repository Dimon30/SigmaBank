package ru.smartcredit.api.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import ru.smartcredit.api.PostgresTestcontainer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["app.require-https=true", "management.server.port=0"],
)
@Import(PostgresTestcontainer::class)
class HttpsSecurityTest {
    @LocalServerPort private var port: Int = 0
    private val client = HttpClient.newHttpClient()

    @Test
    fun `HTTP перенаправляется на HTTPS с сохранением пути и параметров`() {
        val response = get("/api/v1/system/info?probe=1",
            "X-Forwarded-Proto", "http", "X-Forwarded-Host", "sigma.example", "X-Forwarded-Port", "80")
        assertThat(response.statusCode()).isBetween(300, 399)
        assertThat(response.headers().firstValue("Location")).contains("https://sigma.example/api/v1/system/info?probe=1")
    }

    @Test
    fun `HTTPS витрины проходит через шлюз, банковское API требует входа`() {
        val catalog = get("/api/v1/public/shop/catalog",
            "X-Forwarded-Proto", "https", "X-Forwarded-Host", "sigma.example:8446", "X-Forwarded-Port", "8446")
        assertThat(catalog.statusCode()).isEqualTo(200)
        assertThat(catalog.body()).contains("CNC_BASE")

        val protected = get("/api/v1/bank/applications",
            "X-Forwarded-Proto", "https", "X-Forwarded-Host", "sigma.example:8444", "X-Forwarded-Port", "8444")
        assertThat(protected.statusCode()).isEqualTo(401)
    }

    @Test
    fun `проба API из контейнера получает ответ health`() {
        val health = get("/actuator/health", "X-Forwarded-Proto", "https")
        assertThat(health.statusCode()).isEqualTo(200)
        assertThat(health.body()).contains("UP")
    }

    private fun get(path: String, vararg headers: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path")).headers(*headers).GET().build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }
}
