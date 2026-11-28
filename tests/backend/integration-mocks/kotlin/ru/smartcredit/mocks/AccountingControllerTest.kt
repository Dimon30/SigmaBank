package ru.smartcredit.mocks

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import ru.smartcredit.fns.TaxpayerId
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportText

@SpringBootTest(properties = ["mocks.latency-ms=0"])
@AutoConfigureMockMvc
class AccountingControllerTest(@Autowired private val mvc: MockMvc) {

    private fun document(form: String, inn: String): ByteArray =
        mvc.get("/accounting/v1/documents/$form") { param("inn", inn) }
            .andExpect { status { isOk() }; content { contentType(MediaType.APPLICATION_PDF) } }
            .andReturn().response.contentAsByteArray

    private fun parse(pdf: ByteArray) =
        ReportText.parse(Loader.loadPDF(pdf).use { PDFTextStripper().apply { sortByPosition = true }.getText(it) })

    @Test
    fun `декларация по УСН демо-ИП — доходы нарастающим итогом с даты регистрации`() {
        mvc.get("/accounting/v1/documents") { param("inn", "019910040431") }.andExpect {
            status { isOk() }
            jsonPath("$[0].form") { value("USN_DECLARATION") }
            jsonPath("$[0].formats[1]") { value("png") }
        }
        val parsed = parse(document("USN_DECLARATION", "019910040431"))
        assertThat(parsed.kind).isEqualTo(ReportKind.USN_DECLARATION)
        assertThat(parsed.inn).isEqualTo("019910040431")
        assertThat(parsed.revenue).isEqualByComparingTo("4200000")
        // ИП зарегистрирован 15.09.2025: в I квартале и полугодии доходов нет, за 9 месяцев — 16 дней из 108
        assertThat(parsed.lines["110"]).isEqualByComparingTo("0")
        assertThat(parsed.lines["111"]).isEqualByComparingTo("0")
        assertThat(parsed.lines["112"]).isEqualByComparingTo("622000")
    }

    @Test
    fun `отчёт о финансовых результатах организации сходится с ГИР БО`() {
        val parsed = parse(document("INCOME_STATEMENT", "0199100220"))
        assertThat(parsed.kind).isEqualTo(ReportKind.INCOME_STATEMENT)
        assertThat(parsed.revenue).isEqualByComparingTo("86400000")
        assertThat(parsed.netProfit).isEqualByComparingTo("7400000")
    }

    @Test
    fun `скан — PNG первой страницы`() {
        mvc.get("/accounting/v1/documents/USN_DECLARATION") { param("inn", "019910040431"); param("format", "png") }
            .andExpect { status { isOk() }; content { contentType(MediaType.IMAGE_PNG) } }
    }

    @Test
    fun `для произвольного ИНН документов нет — правдоподобный документ на чужой ИНН не формируется`() {
        val inn = TaxpayerId.completeCompany("770123456")
        mvc.get("/accounting/v1/documents") { param("inn", inn) }.andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(0) }
        }
        mvc.get("/accounting/v1/documents/INCOME_STATEMENT") { param("inn", inn) }.andExpect { status { isNotFound() } }
        // Не тот вид документа для клиента — тоже 404
        mvc.get("/accounting/v1/documents/INCOME_STATEMENT") { param("inn", "019910040431") }.andExpect { status { isNotFound() } }
    }
}
