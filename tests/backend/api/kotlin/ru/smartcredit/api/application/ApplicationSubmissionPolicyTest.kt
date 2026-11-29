package ru.smartcredit.api.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.Repayment
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class ApplicationSubmissionPolicyTest {
    private val policy = ApplicationSubmissionPolicy()
    private val mapper = JsonMapper.builder().build()
    private val now = OffsetDateTime.parse("2026-11-25T10:00:00Z")
    private val product = Product(
        id = UUID.randomUUID(), code = "EXPRESS", name = "Экспресс", tagline = "", description = "",
        purposes = listOf(Purpose.WORKING_CAPITAL),
        minAmount = BigDecimal("300000"), maxAmount = BigDecimal("10000000"), minTermMonths = 3, maxTermMonths = 36,
        baseRate = BigDecimal("22.90"), collateral = Collateral.NONE, guaranteeRequired = false,
        minBusinessAgeMonths = 6, autoDecisionLimit = BigDecimal("10000000"), repayment = Repayment.ANNUITY,
        documentsThreshold = BigDecimal("3000000"), requiredDocuments = emptyList(), advantages = emptyList(), sortOrder = 0,
    )
    private val app = Application(
        id = UUID.randomUUID(), number = "TEST-1", companyId = UUID.randomUUID(), applicantId = UUID.randomUUID(),
        productId = product.id, status = ApplicationStatus.DRAFT, amount = product.minAmount, termMonths = product.minTermMonths,
        purpose = Purpose.WORKING_CAPITAL, purposeDescription = null, form = "{}", bkiConsentAt = now,
        submittedAt = null, decidedAt = null, assigneeId = null, version = 0, createdAt = now, updatedAt = now,
    )

    @Test
    fun `при подаче заявки с другой целью требуется её описание`() {
        val other = app.copy(purpose = Purpose.OTHER)
        val supported = product.copy(purposes = product.purposes + Purpose.OTHER)
        for (blank in listOf(null, "", " \t")) {
            assertThat(policy.validate(other.copy(purposeDescription = blank), supported, form()))
                .containsExactly(FieldProblem("purposeDescription", "Опишите, на что нужны деньги"))
        }
        assertThat(policy.validate(other.copy(purposeDescription = "Установить систему вентиляции"), supported, form())).isEmpty()
    }

    @ParameterizedTest
    @CsvSource("300000,3", "300000,36", "10000000,3", "10000000,36")
    fun `границы суммы и срока включены в допустимые условия`(amount: String, term: Int) {
        assertThat(policy.validate(app.copy(amount = BigDecimal(amount), termMonths = term), product, form())).isEmpty()
    }

    @ParameterizedTest
    @CsvSource("299999,3,amount", "10000001,3,amount", "300000,2,termMonths", "300000,37,termMonths")
    fun `выход за лимиты продукта возвращает ошибку нужного поля`(amount: String, term: Int, field: String) {
        val problems = policy.validate(app.copy(amount = BigDecimal(amount), termMonths = term), product, form())

        val message = if (field == "amount") "Сумма по продукту «Экспресс» — от 300 000 ₽ до 10 000 000 ₽"
        else "Срок по продукту — от 3 до 36 мес."
        assertThat(problems).containsExactly(FieldProblem(field, message))
    }

    @Test
    fun `отсутствующий продукт не подменяется проверками условий неизвестного продукта`() {
        val incomplete = app.copy(productId = null, amount = null, termMonths = null, purpose = null)

        assertThat(policy.validate(incomplete, null, form()))
            .containsExactly(FieldProblem("productCode", "Выберите кредитный продукт"))
    }

    @Test
    fun `неподходящая цель содержит название продукта и понятное название цели`() {
        assertThat(policy.validate(app.copy(purpose = Purpose.EQUIPMENT), product, form())).containsExactly(
            FieldProblem("purpose", "Продукт «Экспресс» не подходит для цели «Купить оборудование или транспорт»"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1", "null", "\"9600000\""])
    fun `выручка должна быть положительным JSON числом`(revenue: String) {
        assertThat(policy.validate(app, product, form(revenue = revenue))).containsExactly(
            FieldProblem("form.finance.annualRevenue", "Укажите выручку за последний год"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["-1", "null", "\"0\""])
    fun `платежи должны быть неотрицательным JSON числом`(payments: String) {
        assertThat(policy.validate(app, product, form(payments = payments))).containsExactly(
            FieldProblem("form.finance.monthlyLoanPayments", "Укажите платежи по текущим кредитам (0, если их нет)"),
        )
    }

    @Test
    fun `нулевые платежи и положительная дробная выручка допускаются`() {
        assertThat(policy.validate(app, product, form(revenue = "0.01", payments = "0"))).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(value = Collateral::class, names = ["NONE", "OPTIONAL"])
    fun `необязательный залог не требует дополнительных полей`(collateral: Collateral) {
        assertThat(policy.validate(app, product.copy(collateral = collateral), form())).isEmpty()
    }

    @Test
    fun `обязательный залог требует тип и положительную стоимость`() {
        val secured = product.copy(collateral = Collateral.REQUIRED)

        assertThat(policy.validate(app, secured, form())).containsExactly(
            FieldProblem("form.collateral.type", "Выберите, что будет в залоге"),
            FieldProblem("form.collateral.value", "Укажите примерную стоимость залога"),
        )
        assertThat(policy.validate(app, secured, form(collateral = """{"type":"EQUIPMENT","value":0}"""))).containsExactly(
            FieldProblem("form.collateral.value", "Укажите примерную стоимость залога"),
        )
        assertThat(policy.validate(app, secured, form(collateral = """{"type":"EQUIPMENT","value":0.01}"""))).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["false", "null"])
    fun `поручительство требуется только когда оно предусмотрено продуктом`(guarantee: String) {
        val data = form(guarantee = guarantee)
        assertThat(policy.validate(app, product, data)).isEmpty()
        assertThat(policy.validate(app, product.copy(guaranteeRequired = true), data)).containsExactly(
            FieldProblem("form.guarantee.ownerGuarantee", "Для этого продукта нужно поручительство собственника"),
        )
        assertThat(policy.validate(app, product.copy(guaranteeRequired = true), form(guarantee = "true"))).isEmpty()
    }

    @Test
    fun `согласие БКИ и подтверждение достоверности обязательны независимо от условий продукта`() {
        assertThat(policy.validate(app.copy(bkiConsentAt = null), product, form(accurate = "false"))).containsExactly(
            FieldProblem("bkiConsent", "Нужно согласие на запрос в бюро кредитных историй"),
            FieldProblem("form.confirmations.dataAccurate", "Подтвердите достоверность сведений"),
        )
    }

    @Test
    fun `неполная заявка возвращает все ошибки в порядке шагов формы с прежними сообщениями`() {
        val secured = product.copy(collateral = Collateral.REQUIRED, guaranteeRequired = true)
        val incomplete = app.copy(amount = null, termMonths = null, purpose = null, bkiConsentAt = null)

        assertThat(policy.validate(incomplete, secured, mapper.readTree("{}"))).containsExactly(
            FieldProblem("amount", "Укажите сумму кредита"),
            FieldProblem("termMonths", "Укажите срок кредита"),
            FieldProblem("purpose", "Укажите, на что нужны деньги"),
            FieldProblem("form.finance.annualRevenue", "Укажите выручку за последний год"),
            FieldProblem("form.finance.monthlyLoanPayments", "Укажите платежи по текущим кредитам (0, если их нет)"),
            FieldProblem("form.collateral.type", "Выберите, что будет в залоге"),
            FieldProblem("form.collateral.value", "Укажите примерную стоимость залога"),
            FieldProblem("form.guarantee.ownerGuarantee", "Для этого продукта нужно поручительство собственника"),
            FieldProblem("bkiConsent", "Нужно согласие на запрос в бюро кредитных историй"),
            FieldProblem("form.confirmations.dataAccurate", "Подтвердите достоверность сведений"),
        )
    }

    @Test
    fun `необязательные финансы проверяются при заполнении и убыток допустим`() {
        val valid = mapper.readTree("""{"finance":{"annualRevenue":12000000,"monthlyLoanPayments":0,"netProfit":-100000,"employees":0},"confirmations":{"dataAccurate":true}}""")
        assertThat(policy.validate(app, product, valid)).isEmpty()
        val invalid = mapper.readTree("""{"finance":{"annualRevenue":12000000,"monthlyLoanPayments":0,"netProfit":"abc","employees":1.5},"confirmations":{"dataAccurate":true}}""")
        assertThat(policy.validate(app, product, invalid).map { it.field }).containsExactly("form.finance.netProfit", "form.finance.employees")
    }

    @Test
    fun `частичный необязательный залог и неизвестный тип не проходят отправку`() {
        val optional = product.copy(collateral = Collateral.OPTIONAL)
        assertThat(policy.validate(app, optional, form(collateral = """{"type":"EQUIPMENT"}""")).map { it.field })
            .containsExactly("form.collateral.value")
        assertThat(policy.validate(app, optional, form(collateral = """{"type":"UNKNOWN","value":100000}""")).map { it.field })
            .containsExactly("form.collateral.type")
    }

    private fun form(
        revenue: String = "9600000", payments: String = "0", collateral: String = "{}",
        guarantee: String = "false", accurate: String = "true",
    ): JsonNode = mapper.readTree("""
        {"finance":{"annualRevenue":$revenue,"monthlyLoanPayments":$payments},
         "collateral":$collateral,"guarantee":{"ownerGuarantee":$guarantee},
         "confirmations":{"dataAccurate":$accurate}}
    """.trimIndent())
}
