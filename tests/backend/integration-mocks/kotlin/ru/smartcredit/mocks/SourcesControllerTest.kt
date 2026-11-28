package ru.smartcredit.mocks

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest(properties = ["mocks.latency-ms=0"])
@AutoConfigureMockMvc
class SourcesControllerTest(@Autowired private val mvc: MockMvc) {

    @Test
    fun `Прозрачный бизнес — категория МСП по 209-ФЗ`() {
        mvc.get("/pb/v1/taxpayer") { param("inn", "019910010109") }.andExpect {
            status { isOk() }
            jsonPath("$.averageHeadcount") { value(6) }
            jsonPath("$.smbCategory") { value("MICRO") }
            jsonPath("$.taxRegimes[0]") { value("УСН") }
        }
    }

    @Test
    fun `ГИР БО — коды строк ФСБУ 4_2023 для юрлица и 404 для ИП`() {
        mvc.get("/girbo/v1/statements") { param("inn", "0199100220") }.andExpect {
            status { isOk() }
            jsonPath("$.financialResults['2110']") { value(86400000) }
            jsonPath("$.financialResults['2400']") { value(7400000) }
            jsonPath("$.balance['1600']") { exists() }
        }
        mvc.get("/girbo/v1/statements") { param("inn", "019910010109") }.andExpect { status { isNotFound() } }
    }

    @Test
    fun `БКИ — без согласия отчёт не выдаётся`() {
        mvc.post("/bki/v1/reports") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"inn":"0199100559"}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.code") { value("CONSENT_REQUIRED") } }
    }

    @Test
    fun `БКИ — просрочка 90+ и текущая задолженность у Опора Строй`() {
        mvc.post("/bki/v1/reports") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"inn":"0199100559","consentDate":"2026-10-21"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.summary.worstOverdueDays24m") { value(97) }
            jsonPath("$.summary.currentOverdue") { value(1150000) }
        }
    }

    @Test
    fun `АБС — обороты клиента банка`() {
        mvc.get("/abs/v1/clients/0199100220/turnover").andExpect {
            status { isOk() }
            jsonPath("$.isClient") { value(true) }
            jsonPath("$.averageMonthlyCredit") { value(7200000) }
        }
    }
}
