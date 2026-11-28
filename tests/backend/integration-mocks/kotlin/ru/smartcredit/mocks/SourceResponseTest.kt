package ru.smartcredit.mocks

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.registry.CompanyProfile
import ru.smartcredit.mocks.registry.CompanyRegistry
import ru.smartcredit.mocks.registry.CreditHistory
import ru.smartcredit.mocks.registry.Obligation
import ru.smartcredit.mocks.sources.BkiRequest
import ru.smartcredit.mocks.sources.BkiSummary
import ru.smartcredit.mocks.sources.CreditHistoryController
import ru.smartcredit.mocks.sources.SourceProfiles
import ru.smartcredit.mocks.sources.TaxpayerController
import ru.smartcredit.mocks.sources.TurnoverController
import java.math.BigDecimal
import java.time.LocalDate

class SourceResponseTest {
    private val inn = "0199100220"
    private val original = CompanyRegistry().find(inn)!!

    @ParameterizedTest
    @CsvSource(
        "15,120000000,MICRO", "16,120000000,SMALL", "15,120000001,SMALL",
        "100,800000000,SMALL", "101,800000000,MEDIUM", "100,800000001,MEDIUM",
        "250,2000000000,MEDIUM", "251,2000000000,NULL", "250,2000000001,NULL", nullValues = ["NULL"],
    )
    fun `категория МСП учитывает обе границы численности и дохода`(employees: Int, income: BigDecimal, category: String?) {
        val p = original.copy(taxpayer = original.taxpayer.copy(employees = employees, incomeLastYear = income))
        val response = TaxpayerController(profiles(p), Simulation(0)).taxpayer(inn)
        assertThat(response.smbCategory).isEqualTo(category)
        assertThat(response.income).isEqualByComparingTo(income)
    }

    @Test
    fun `у ИП открытые сведения не раскрывают показатели бухгалтерской отчётности`() {
        val p = CompanyRegistry().find("019910010109")!!
        val response = TaxpayerController(profiles(p), Simulation(0)).taxpayer(p.extract.inn)
        assertThat(response.income).isNull()
        assertThat(response.expenses).isNull()
        assertThat(response.taxRegimes).isNotEmpty()
    }

    @Test
    fun `закрытые обязательства сохраняются в истории но не увеличивают текущую нагрузку`() {
        fun obligation(outstanding: Int, payment: Int, overdue: Int, days: Int, closed: Boolean) = Obligation(
            "LOAN", "Банк", BigDecimal(1000), LocalDate.of(2020, 1, 1), 36,
            BigDecimal(outstanding), BigDecimal(payment), BigDecimal(overdue), days, closed,
        )
        val p = original.copy(
            extract = original.extract.copy(shortName = null, fullName = "Компания без краткого наименования"),
            creditHistory = CreditHistory(listOf(
                obligation(80, 10, 2, 7, false), obligation(999, 77, 55, 97, true), obligation(40, 5, 0, 0, false),
            ), 1, 2, 3),
        )
        val controller = CreditHistoryController(profiles(p), Simulation(0))
        val request = BkiRequest(inn, LocalDate.of(2026, 10, 21))
        val response = controller.bki(request)
        assertThat(response.summary).isEqualTo(BkiSummary(2, BigDecimal(120), BigDecimal(15), BigDecimal(2), 97))
        assertThat(response.obligations.map { it.status }).containsExactly("ACTIVE", "CLOSED", "ACTIVE")
        assertThat(response.obligations.map { it.currency }).containsOnly("RUB")
        assertThat(response.subjectName).isEqualTo("Компания без краткого наименования")
        assertThat(response.subjectInn).isEqualTo(inn)
        assertThat(response.inquiries30d).isEqualTo(1)
        assertThat(response.inquiries180d).isEqualTo(2)
        assertThat(response.rejections180d).isEqualTo(3)
        assertThat(controller.bki(request).reportId).isEqualTo(response.reportId)
    }

    @ParameterizedTest
    @CsvSource("NULL,false,0,NULL", "0,true,12,0", "1234567.50,true,12,1148148", nullValues = ["NULL"])
    fun `АБС сохраняет отсутствие оборотов нулевой оборот и округление списаний`(
        credit: BigDecimal?, client: Boolean, months: Int, debit: BigDecimal?,
    ) {
        val response = TurnoverController(profiles(original.copy(monthlyTurnover = credit)), Simulation(0)).turnover(inn)
        assertThat(response.isClient).isEqualTo(client)
        assertThat(response.months).isEqualTo(months)
        assertThat(response.averageMonthlyCredit).isEqualTo(credit)
        assertThat(response.averageMonthlyDebit).isEqualTo(debit)
    }

    private fun profiles(p: CompanyProfile): SourceProfiles = mock(SourceProfiles::class.java).also {
        `when`(it.load(p.extract.inn)).thenReturn(p)
    }
}
