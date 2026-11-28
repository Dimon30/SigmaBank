package ru.smartcredit.api

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get

class ApiApplicationTests : ApiTest() {
    @Autowired private lateinit var flyway: Flyway

    @Test
    fun `миграции применяются и сервис отдаёт версию схемы`() {
        mvc.get("/api/v1/system/info").andExpect {
            status { isOk() }
            jsonPath("$.schemaVersion") { value(flyway.info().current().version.version) }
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
    fun `закрытые эндпоинты требуют входа`() {
        mvc.get("/api/v1/client/applications").andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("UNAUTHORIZED") }
        }
    }
}
