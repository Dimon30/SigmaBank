package ru.smartcredit.api.application

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import ru.smartcredit.api.application.query.ApplicationEstimateQuery
import ru.smartcredit.api.application.query.ApplicationTermsQuery
import ru.smartcredit.api.product.CalculationResult
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ProductCalculator
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.Repayment
import java.math.BigDecimal
import java.util.UUID

class ApplicationTermsQueryTest {
    private val product = Product(
        id = UUID.randomUUID(), code = "TEST", name = "Кредит", tagline = "", description = "",
        purposes = listOf(Purpose.EQUIPMENT), minAmount = BigDecimal.ONE, maxAmount = BigDecimal("10000000"),
        minTermMonths = 1, maxTermMonths = 60, baseRate = BigDecimal("20.25"), collateral = Collateral.NONE,
        guaranteeRequired = false, minBusinessAgeMonths = 6, autoDecisionLimit = BigDecimal("5000000"),
        repayment = Repayment.ANNUITY, documentsThreshold = BigDecimal("1000000"),
        requiredDocuments = listOf("ОФР"), advantages = emptyList(), sortOrder = 0,
    )
    private val products = mockk<ProductRepository> { every { findById(product.id) } returns product }
    private val calculator = mockk<ProductCalculator>()
    private val query = ApplicationTermsQuery(products, ApplicationEstimateQuery(calculator))

    @Test
    fun `предварительный расчёт использует выбранный продукт и округляет платёж и переплату независимо`() {
        val amount = BigDecimal("2000000")
        every { calculator.calculate(product, amount, 24) } returns calculation()

        val terms = query.read(application(amount, 24))

        assertThat(terms.requestedProduct).isSameAs(product)
        assertThat(terms.product!!.code).isEqualTo("TEST")
        assertThat(terms.product.repayment).isEqualTo(Repayment.ANNUITY)
        assertThat(terms.purpose!!.code).isEqualTo(Purpose.EQUIPMENT)
        assertThat(terms.requiredDocuments).containsExactly("ОФР")
        assertThat(terms.estimate!!.rate).isEqualByComparingTo("20.25")
        assertThat(terms.estimate.monthlyPayment).isEqualByComparingTo("123457")
        assertThat(terms.estimate.overpayment).isEqualByComparingTo("48235")
        assertThat(terms.estimate.note).isEqualTo("Предварительный расчёт по базовой ставке")
        verify(exactly = 1) { calculator.calculate(product, amount, 24) }
    }

    @ParameterizedTest
    @CsvSource("1000000,0", "1000001,1")
    fun `список документов учитывает границу суммы без округления`(amount: BigDecimal, count: Int) {
        every { calculator.calculate(product, amount, 24) } returns calculation()
        assertThat(query.read(application(amount, 24)).requiredDocuments).hasSize(count)
    }

    @ParameterizedTest
    @CsvSource("NULL,24", "2000000,NULL", "0,24", "-1,24", "2000000,0", "2000000,-1", nullValues = ["NULL"])
    fun `неполные или некорректные условия не запускают расчёт`(amount: BigDecimal?, term: Int?) {
        val terms = query.read(application(amount, term))
        assertThat(terms.product).isNotNull()
        assertThat(terms.estimate).isNull()
        if (amount == null) assertThat(terms.requiredDocuments).isEmpty()
        if (amount == BigDecimal("2000000")) assertThat(terms.requiredDocuments).containsExactly("ОФР")
        verify { calculator wasNot Called }
    }

    @Test
    fun `без продукта цель сохраняется но расчёта и запроса продукта нет`() {
        val terms = query.read(application(BigDecimal("2000000"), 24, productId = null))
        assertThat(terms.requestedProduct).isNull()
        assertThat(terms.product).isNull()
        assertThat(terms.requiredDocuments).isEmpty()
        assertThat(terms.estimate).isNull()
        assertThat(terms.purpose!!.title).isEqualTo("Купить оборудование или транспорт")
        verify { listOf(products, calculator) wasNot Called }
    }

    @Test
    fun `отсутствующий продукт не подменяется активным а незаданная цель остаётся пустой`() {
        every { products.findById(product.id) } returns null
        val terms = query.read(application(BigDecimal("2000000"), 24, purpose = null))
        assertThat(terms.requestedProduct).isNull()
        assertThat(terms.product).isNull()
        assertThat(terms.purpose).isNull()
        assertThat(terms.estimate).isNull()
        assertThat(terms.requiredDocuments).isEmpty()
        verify(exactly = 1) { products.findById(product.id) }
        verify { calculator wasNot Called }
    }

    private fun calculation(): CalculationResult = mockk {
        every { monthlyPayment } returns BigDecimal("123456.50")
        every { overpayment } returns BigDecimal("48234.50")
    }

    private fun application(amount: BigDecimal?, term: Int?, productId: UUID? = product.id, purpose: Purpose? = Purpose.EQUIPMENT): Application = mockk {
        every { this@mockk.productId } returns productId
        every { this@mockk.amount } returns amount
        every { termMonths } returns term
        every { this@mockk.purpose } returns purpose
    }
}
