package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class DashboardTest : ApiTest() {

    @Test
    fun `дашборд — воронка, текущая очередь, источники и причины, клиенту недоступен`() {
        val analyst = tokenFor("analyst")
        mvc.get("/api/v1/bank/dashboard") {
            header("Authorization", "Bearer $analyst")
            param("days", "30")
        }.andExpect {
            status { isOk() }
            jsonPath("$.days") { value(30) }
            jsonPath("$.funnel.length()") { value(7) }
            jsonPath("$.funnel[0].title") { value("Отправлены в банк") }
            jsonPath("$.productFunnel.length()") { value(6) }
            jsonPath("$.productFunnel[0].title") { value("Создали черновик") }
            jsonPath("$.now.waitingSpecialist") { isNumber() }
            jsonPath("$.sources") { isArray() }
            jsonPath("$.reasons") { isArray() }
        }
        mvc.get("/api/v1/bank/dashboard") { header("Authorization", "Bearer ${tokenFor("demo-coffee")}") }
            .andExpect { status { isForbidden() } }
    }
}
