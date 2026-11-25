package ru.smartcredit.api.application

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

class ApplicationSubmissionValidatorTest {
    private val products = mockk<ProductRepository>()
    private val policy = mockk<ApplicationSubmissionPolicy>()
    private val json = Jsonb(JsonMapper.builder().build())
    private val validator = ApplicationSubmissionValidator(products, json, policy)
    private val productId = UUID.randomUUID()
    private val product = mockk<Product>()

    @Test
    fun `выбранный продукт и разобранные значения формы передаются политике без преобразований`() {
        val app = application(form = """{"finance":{"annualRevenue":9600000.25},"confirmations":{"dataAccurate":false}}""")
        val form = slot<JsonNode>()
        val problems = listOf(FieldProblem("form.confirmations.dataAccurate", "Подтвердите достоверность сведений"))
        every { products.findById(productId) } returns product
        every { policy.validate(app, product, capture(form)) } returns problems

        assertThat(validator.validate(app)).isSameAs(problems)

        assertThat(form.captured.at("/finance/annualRevenue").decimalValue()).isEqualByComparingTo("9600000.25")
        assertThat(form.captured.at("/confirmations/dataAccurate").asBoolean()).isFalse()
        verify(exactly = 1) { products.findById(productId) }
        verify(exactly = 1) { policy.validate(app, product, any()) }
    }

    @Test
    fun `заявка без выбранного продукта не обращается к репозиторию`() {
        val app = application(productId = null)
        val problems = listOf(FieldProblem("productCode", "Выберите кредитный продукт"))
        every { policy.validate(app, null, any()) } returns problems

        assertThat(validator.validate(app)).isSameAs(problems)

        verify { products wasNot Called }
        verify(exactly = 1) { policy.validate(app, null, any()) }
    }

    @Test
    fun `удалённый продукт передаётся политике как отсутствующий и возвращает её ошибки`() {
        val app = application()
        val problems = listOf(FieldProblem("productCode", "Выберите кредитный продукт"))
        every { products.findById(productId) } returns null
        every { policy.validate(app, null, any()) } returns problems

        assertThat(validator.validate(app)).isSameAs(problems)

        verify(exactly = 1) { products.findById(productId) }
        verify(exactly = 1) { policy.validate(app, null, any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " \n\t ", "{}"])
    fun `пустая форма передаётся политике как пустой объект`(raw: String) {
        val app = application(productId = null, form = raw)
        val form = slot<JsonNode>()
        every { policy.validate(app, null, capture(form)) } returns emptyList()

        assertThat(validator.validate(app)).isEmpty()

        assertThat(form.captured.isObject).isTrue()
        assertThat(form.captured.size()).isZero()
        verify { products wasNot Called }
    }

    @Test
    fun `JSON null не подменяется объектом или значениями по умолчанию`() {
        val app = application(productId = null, form = "null")
        val form = slot<JsonNode>()
        every { policy.validate(app, null, capture(form)) } returns emptyList()

        assertThat(validator.validate(app)).isEmpty()

        assertThat(form.captured.isNull).isTrue()
    }

    @Test
    fun `некорректный JSON не скрывается за ошибками заполнения формы`() {
        val app = application(productId = null, form = "{broken")

        assertThatThrownBy { validator.validate(app) }.isInstanceOf(JacksonException::class.java)

        verify { listOf(policy, products) wasNot Called }
    }

    private fun application(productId: UUID? = this.productId, form: String = "{}"): Application = mockk {
        every { this@mockk.productId } returns productId
        every { this@mockk.form } returns form
    }
}
