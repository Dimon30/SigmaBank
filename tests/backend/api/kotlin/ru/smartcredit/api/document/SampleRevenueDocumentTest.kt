package ru.smartcredit.api.document

import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.TaxpayerId
import ru.smartcredit.fns.reports.ReportText

class SampleRevenueDocumentTest : ApiTest() {
    @Autowired private lateinit var samples: SampleRevenueDocument
    @Autowired private lateinit var companies: CompanyRepository

    @ParameterizedTest
    @ValueSource(strings = ["demo-coffee", "demo-metal", "demo-trans", "demo-market", "demo-stroy", "demo-soft"])
    fun `каждый демо-клиент скачивает распознаваемый тестовый документ со своим ИНН`(login: String) {
        val token = tokenFor(login)
        val company = mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }
            .andReturn().response.contentAsString.let { mapper.readTree(it) }
        val file = mvc.get("/api/v1/client/demo-documents/TEST_REVENUE") { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() }; content { contentType(MediaType.APPLICATION_PDF) } }
            .andReturn().response.contentAsByteArray
        val text = Loader.loadPDF(file).use { PDFTextStripper().apply { sortByPosition = true }.getText(it) }
        val report = ReportText.parse(text)
        assertThat(report.inn).isEqualTo(company.get("inn").asString())
        assertThat(report.revenue).isPositive()
        assertThat(report.year).isEqualTo(DocumentEvidencePolicy.latestYear())
        assertThat(text).contains("ТЕСТОВЫЙ ДОКУМЕНТ", "ВЫМЫШЛЕННЫЕ ДАННЫЕ")
    }

    @Test
    fun `для новой компании без бухгалтерии создаётся помеченный образец с её реквизитами`() {
        val original = companies.findByInn("0199100220")!!
        val company = original.copy(inn = TaxpayerId.completeCompany("770123456"), fullName = "ООО Новая компания", shortName = null, brand = null)
        val text = Loader.loadPDF(samples.generate(company)).use { PDFTextStripper().apply { sortByPosition = true }.getText(it) }
        val report = ReportText.parse(text)
        assertThat(report.inn).isEqualTo(company.inn)
        assertThat(report.revenue).isEqualByComparingTo("12000000")
        assertThat(text).contains("ООО Новая компания", "ТЕСТОВЫЙ ДОКУМЕНТ")
    }

    @Test
    fun `образцы доступны только клиенту и только после входа`() {
        mvc.get("/api/v1/client/demo-documents/TEST_REVENUE").andExpect { status { isUnauthorized() } }
        mvc.get("/api/v1/client/demo-documents/TEST_REVENUE") { header("Authorization", "Bearer ${tokenFor("analyst")}") }
            .andExpect { status { isForbidden() } }
    }
}
