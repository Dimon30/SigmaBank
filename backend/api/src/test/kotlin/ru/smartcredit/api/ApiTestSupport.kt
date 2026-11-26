package ru.smartcredit.api

import ru.smartcredit.fns.RegistryXmlWriter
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
import ru.smartcredit.fns.TaxpayerId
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
            val bytes = RegistryXmlWriter.write(extract(inn))
            exchange.responseHeaders.add("Content-Type", "application/xml;charset=windows-1251")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        createContext("/pb/v1/taxpayer") { ex ->
            val inn = ex.requestURI.query.substringAfter("inn=")
            val income = if (inn.length == 10) "31000000" else "null"
            json(ex, 200, """{"inn":"$inn","year":2025,"averageHeadcount":6,"taxRegimes":["УСН"],"income":$income,"expenses":null,
                "taxesPaid":100000,"arrears":0,"taxOffencesCount":0,"massAddress":false,"massHead":false,"unreliableInfo":false,
                "smbCategory":"MICRO"}""")
        }
        createContext("/girbo/v1/statements") { ex ->
            val inn = ex.requestURI.query.substringAfter("inn=")
            if (inn.length == 12) json(ex, 404, """{"code":"NOT_FOUND","message":"ИП не сдают отчётность"}""")
            else json(ex, 200, """{"inn":"$inn","year":2025,"balance":{"1600":20000000},"financialResults":{"2110":31000000,"2400":2500000}}""")
        }
        createContext("/bki/v1/reports") { ex ->
            val body = ex.requestBody.readAllBytes().decodeToString()
            val inn = Regex("\"inn\":\"(\\d+)\"").find(body)!!.groupValues[1]
            val loans = if (inn == "019910010109") """[{"type":"Кредит","creditor":"Банк А","amount":800000,"openedAt":"2025-02-01",
                "termMonths":24,"outstanding":380000,"monthlyPayment":38000,"currentOverdue":0,"worstOverdueDays24m":0,"status":"ACTIVE"}]""" else "[]"
            val monthly = if (inn == "019910010109") 38000 else 0
            json(ex, 200, """{"reportId":"r","generatedAt":"2026-10-21","subjectInn":"$inn","subjectName":"Тест","obligations":$loans,
                "summary":{"activeObligations":${if (monthly > 0) 1 else 0},"totalOutstanding":0,"monthlyPayments":$monthly,
                "currentOverdue":0,"worstOverdueDays24m":0},"inquiries30d":0,"inquiries180d":1,"rejections180d":0}""")
        }
        createContext("/esign/v1/signatures") { ex ->
            val body = ex.requestBody.readAllBytes().decodeToString()
            val hash = Regex("\"documentHash\":\"([0-9a-f]+)\"").find(body)!!.groupValues[1]
            json(ex, 200, """{"signatureId":"PEP-TEST-1","method":"PEP","documentHash":"$hash","signedAt":"2026-10-21T10:00:00Z"}""")
        }
        createContext("/abs/v1/disbursements") { ex ->
            val body = ex.requestBody.readAllBytes().decodeToString()
            val inn = Regex("\"inn\":\"(\\d+)\"").find(body)!!.groupValues[1]
            val amount = Regex("\"amount\":([0-9.]+)").find(body)!!.groupValues[1]
            val ip = inn.length == 12
            json(ex, 200, """{"disbursementId":"DSB-TEST","loanAccount":"${if (ip) "45406" else "45206"}810000000000001",
                "settlementAccount":"${if (ip) "40802" else "40702"}810000000000001","amount":$amount,
                "disbursedAt":"2026-10-21T10:05:00Z"}""")
        }
        createContext("/abs/v1/clients/") { ex ->
            val inn = ex.requestURI.path.substringAfter("/clients/").substringBefore("/")
            val client = inn == "019910010109"
            json(ex, 200, """{"inn":"$inn","isClient":$client,"months":${if (client) 12 else 0},
                "averageMonthlyCredit":${if (client) 820000 else "null"},"averageMonthlyDebit":null}""")
        }
        start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    private fun json(exchange: com.sun.net.httpserver.HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    fun extract(inn: String): RegistryExtract = when (TaxpayerId.kindOf(inn)) {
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

    protected fun apiJson(body: String) = apiContractView(mapper.readTree(body), mapper)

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
