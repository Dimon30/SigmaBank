package ru.smartcredit.api

import com.sun.net.httpserver.HttpServer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.testcontainers.postgresql.PostgreSQLContainer
import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.RegistryXml
import ru.smartcredit.fns.Requisites
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.time.LocalDate

@TestConfiguration(proxyBeanMethods = false)
class PostgresTestcontainer {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:17-alpine")
}

/** Заглушка реестра для тестов: выписка в формате ФНС для любого корректного ИНН. */
object FakeRegistry {
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/egrul/v1/extract") { exchange ->
            val inn = exchange.requestURI.query.substringAfter("inn=")
            val bytes = RegistryXml.write(extract(inn))
            exchange.responseHeaders.add("Content-Type", "application/xml;charset=windows-1251")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    fun extract(inn: String): RegistryExtract = when (Requisites.kindOf(inn)) {
        EntityKind.IP -> RegistryExtract(
            kind = EntityKind.IP, inn = inn, ogrn = "323011000002711",
            fullName = "Индивидуальный предприниматель ТЕСТОВА АННА СЕРГЕЕВНА",
            registeredAt = LocalDate.of(2023, 5, 10), head = PersonName("ТЕСТОВА", "АННА", "СЕРГЕЕВНА"), gender = 2,
            mainActivity = Activity("56.30", "Подача напитков"),
        )
        else -> RegistryExtract(
            kind = EntityKind.UL, inn = inn, ogrn = "1200110002740", kpp = inn.take(4) + "01001",
            fullName = "ОБЩЕСТВО С ОГРАНИЧЕННОЙ ОТВЕТСТВЕННОСТЬЮ \"ТЕСТ\"", shortName = "ООО \"ТЕСТ\"",
            registeredAt = LocalDate.of(2020, 3, 17), regionCode = "01", regionName = "Республика Адыгея",
            head = PersonName("ТЕСТОВ", "ИГОРЬ", "ВИКТОРОВИЧ"), headTitle = "ГЕНЕРАЛЬНЫЙ ДИРЕКТОР",
            mainActivity = Activity("25.62", "Обработка металлических изделий механическая"),
        )
    }
}

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainer::class)
abstract class ApiTest {
    @Autowired
    protected lateinit var mvc: MockMvc

    @Autowired
    protected lateinit var mapper: JsonMapper

    /** Вход демо-персоны, возвращает Bearer-токен. */
    protected fun tokenFor(login: String): String {
        val body = mvc.post("/api/v1/auth/demo-login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"$login"}"""
        }.andReturn().response.contentAsString
        return mapper.readTree(body).get("accessToken").asString()
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registry(registry: DynamicPropertyRegistry) {
            registry.add("app.integrations.mocks-base-url") { FakeRegistry.baseUrl }
        }
    }
}
