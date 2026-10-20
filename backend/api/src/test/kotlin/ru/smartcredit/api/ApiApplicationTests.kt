package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class ApiApplicationTests : ApiTest() {

    @Test
    fun `миграции применяются и сервис отдаёт версию схемы`() {
        mvc.get("/api/v1/system/info").andExpect {
            status { isOk() }
            jsonPath("$.schemaVersion") { isNotEmpty() }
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
