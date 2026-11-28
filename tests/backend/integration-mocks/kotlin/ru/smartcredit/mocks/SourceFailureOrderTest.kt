package ru.smartcredit.mocks

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.mocks.common.Fault
import ru.smartcredit.mocks.common.FaultMode
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source

@SpringBootTest(properties = ["mocks.latency-ms=0"])
@AutoConfigureMockMvc
class SourceFailureOrderTest(@Autowired private val mvc: MockMvc, @Autowired private val simulation: Simulation) {
    @AfterEach
    fun resetFaults() = simulation.clear()

    @ParameterizedTest
    @EnumSource(value = Source::class, names = ["PB", "GIRBO", "BKI", "ABS"])
    fun `неверный ИНН отклоняется раньше сбоя источника и проверки согласия`(source: Source) {
        simulation.set(Fault(source, FaultMode.ERROR))
        request(source, "0000000000", withConsent = false).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INN") }
            jsonPath("$.message") { value("ИНН 0000000000 не прошёл проверку контрольных чисел") }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Source::class, names = ["PB", "GIRBO", "BKI", "ABS"])
    fun `сбой применяется к валидному запросу а очистка восстанавливает источник`(source: Source) {
        simulation.set(Fault(source, FaultMode.ERROR))
        request(source, "0199100220").andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.code") { value("SOURCE_UNAVAILABLE") }
            jsonPath("$.message") { value("$source: внутренняя ошибка источника") }
        }
        simulation.clear()
        request(source, "0199100220").andExpect { status { isOk() } }
    }

    @ParameterizedTest
    @ValueSource(strings = ["0199100220", "0199100661"])
    fun `БКИ проверяет согласие до общего сбоя и принудительного таймаута профиля`(inn: String) {
        simulation.set(Fault(Source.BKI, FaultMode.ERROR))
        request(Source.BKI, inn, withConsent = false).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CONSENT_REQUIRED") }
        }
    }

    @Test
    fun `ГИР БО применяет сбой до ответа об отсутствии отчётности ИП`() {
        simulation.set(Fault(Source.GIRBO, FaultMode.ERROR))
        request(Source.GIRBO, "019910010109").andExpect { status { isServiceUnavailable() } }
        simulation.clear()
        request(Source.GIRBO, "019910010109").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
        }
    }

    private fun request(source: Source, inn: String, withConsent: Boolean = true): ResultActionsDsl = when (source) {
        Source.PB -> mvc.get("/pb/v1/taxpayer") { param("inn", inn) }
        Source.GIRBO -> mvc.get("/girbo/v1/statements") { param("inn", inn) }
        Source.ABS -> mvc.get("/abs/v1/clients/$inn/turnover")
        Source.BKI -> mvc.post("/bki/v1/reports") {
            contentType = MediaType.APPLICATION_JSON
            content = if (withConsent) """{"inn":"$inn","consentDate":"2026-10-21"}""" else """{"inn":"$inn"}"""
        }
        else -> error("Этот источник не входит в набор проверок")
    }
}
