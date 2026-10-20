package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.testcontainers.postgresql.PostgreSQLContainer

@TestConfiguration(proxyBeanMethods = false)
class PostgresTestcontainer {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:17-alpine")
}

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainer::class)
class ApiApplicationTests(@Autowired private val mvc: MockMvc) {

    @Test
    fun `миграции применяются и сервис отдаёт версию схемы`() {
        mvc.get("/api/v1/system/info").andExpect {
            status { isOk() }
            jsonPath("$.schemaVersion") { value("1") }
        }
    }

    @Test
    fun `OpenAPI-спецификация доступна`() {
        mvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            jsonPath("$.info.title") { value("Умный кредитный кабинет — API") }
        }
    }

    @Test
    fun `закрытые эндпоинты недоступны без авторизации`() {
        mvc.get("/api/v1/client/applications").andExpect {
            status { isForbidden() }
        }
    }
}
