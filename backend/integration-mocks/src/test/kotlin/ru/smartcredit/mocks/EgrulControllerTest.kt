package ru.smartcredit.mocks

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.RegistryXml
import ru.smartcredit.mocks.common.Fault
import ru.smartcredit.mocks.common.FaultMode
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source

@SpringBootTest(properties = ["mocks.latency-ms=0"])
@AutoConfigureMockMvc
class EgrulControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val simulation: Simulation,
) {
    @AfterEach
    fun resetFaults() = simulation.clear()

    private fun extract(inn: String): ByteArray =
        mvc.get("/egrul/v1/extract") { param("inn", inn) }
            .andExpect { status { isOk() } }
            .andReturn().response.contentAsByteArray

    @Test
    fun `выписка демо-компании валидна по XSD ФНС и содержит её сведения`() {
        val xml = extract("0199100220")
        assertThat(RegistryXml.validate(xml, EntityKind.UL)).isEmpty()
        val read = RegistryXml.read(xml)
        assertThat(read.shortName).isEqualTo("ООО \"ДЕМО-МЕТАЛЛ\"")
        assertThat(read.mainActivity?.code).isEqualTo("25.62")
    }

    @Test
    fun `выписка ИП валидна по XSD ЕГРИП`() {
        val xml = extract("019910010109")
        assertThat(RegistryXml.validate(xml, EntityKind.IP)).isEmpty()
        assertThat(RegistryXml.read(xml).head?.lastName).isEqualTo("КОФЕЙНИКОВА")
    }

    @Test
    fun `любой корректный ИНН получает детерминированные валидные сведения`() {
        val first = extract("7707083893")
        val second = extract("7707083893")
        assertThat(RegistryXml.validate(first, EntityKind.UL)).isEmpty()
        assertThat(RegistryXml.read(first)).isEqualTo(RegistryXml.read(second))
    }

    @Test
    fun `некорректный ИНН отклоняется`() {
        mvc.get("/egrul/v1/extract") { param("inn", "0199100221") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INN") }
        }
    }

    @Test
    fun `включённый сбой возвращает 503`() {
        simulation.set(Fault(Source.EGRUL, FaultMode.ERROR))
        mvc.get("/egrul/v1/extract") { param("inn", "0199100220") }.andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.code") { value("SOURCE_UNAVAILABLE") }
        }
    }
}
