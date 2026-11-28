package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.http.HttpStatus
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.Repayment
import java.math.BigDecimal
import java.util.UUID

class EmployeeDecisionPolicyTest {
    private val product = Product(
        id = UUID.randomUUID(), code = "INVESTMENT", name = "Инвестиционный", tagline = "", description = "",
        purposes = listOf(Purpose.EQUIPMENT), minAmount = BigDecimal("1000000"), maxAmount = BigDecimal("50000000"),
        minTermMonths = 3, maxTermMonths = 60, baseRate = BigDecimal("22.90"), collateral = Collateral.REQUIRED,
        guaranteeRequired = true, minBusinessAgeMonths = 12, autoDecisionLimit = BigDecimal("10000000"),
        repayment = Repayment.ANNUITY, documentsThreshold = BigDecimal.ZERO,
        requiredDocuments = emptyList(), advantages = emptyList(), sortOrder = 0,
    )

    @Test
    fun `ставка по умолчанию учитывает грейд а без грейда остаётся базовой`() {
        val base = offer()
        assertThat(base.rate).isEqualByComparingTo("22.90")
        assertThat(base.monthlyPayment).isEqualByComparingTo("562660.94")
        val riskPremium = offer(grade = Grade.C)
        assertThat(riskPremium.rate).isEqualByComparingTo("25.90")
        assertThat(riskPremium.monthlyPayment).isEqualByComparingTo("597625.93")
    }

    @Test
    fun `явная ставка заменяет премию грейда а платёж считается до округления ставки`() {
        val result = offer(rate = "24.405", grade = Grade.E)
        assertThat(result.rate).isEqualTo(BigDecimal("24.41"))
        assertThat(result.monthlyPayment).isEqualByComparingTo("580070.47")
    }

    @ParameterizedTest
    @CsvSource("1000000,3", "50000000,60")
    fun `границы продукта включены в допустимые условия`(amount: String, term: Int) {
        val result = offer(amount = amount, term = term, role = Role.HEAD)
        assertThat(result.amount).isEqualByComparingTo(amount)
        assertThat(result.termMonths).isEqualTo(term)
    }

    @ParameterizedTest
    @CsvSource(
        "999999.99,3,22.90", "50000000.01,60,22.90", "1000000,2,22.90", "1000000,61,22.90", "1000000,3,22.899",
    )
    fun `условия за границами продукта отклоняются до округления`(amount: String, term: Int, rate: String) {
        val error = assertThrows(UnprocessableException::class.java) {
            offer(amount, term, rate, role = Role.HEAD)
        }
        assertThat(error.code).isEqualTo("BAD_TERMS")
        assertThat(error.status).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT)
    }

    @Test
    fun `лимит аналитика включён а превышение доступно руководителю`() {
        assertThat(offer(amount = "30000000").amount).isEqualByComparingTo("30000000")
        val error = assertThrows(ApiException::class.java) { offer(amount = "30000000.01") }
        assertThat(error.code).isEqualTo("ABOVE_ANALYST_LIMIT")
        assertThat(error.status).isEqualTo(HttpStatus.FORBIDDEN)
        assertThat(offer(amount = "30000000.01", role = Role.HEAD).amount).isEqualByComparingTo("30000000.01")
    }

    @Test
    fun `ошибки продукта перечисляются вместе и имеют приоритет над лимитом аналитика`() {
        val error = assertThrows(UnprocessableException::class.java) {
            offer(amount = "50000001", term = 2, rate = "22.89")
        }
        assertThat(error.code).isEqualTo("BAD_TERMS")
        assertThat(error.message).isEqualTo("Сумма вне лимитов продукта: 1 000 000 ₽ — 50 000 000 ₽; " +
            "Срок вне лимитов продукта: 3–60 мес.; Ставка не может быть ниже базовой ставки продукта 22.90%")
    }

    private fun offer(
        amount: String = "20000000",
        term: Int = 60,
        rate: String? = null,
        grade: Grade? = null,
        role: Role = Role.UNDERWRITER,
    ) = EmployeeDecisionPolicy.offer(product, BigDecimal(amount), term, rate?.let(::BigDecimal), grade, role)
}
