package ru.smartcredit.api.product

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest

class CreditInputContractTest : ApiTest() {
    @Test fun `общие ограничения доступны без входа а сроки продукта находятся внутри его границ`() {
        val options = apiJson(mvc.get("/api/v1/products/input-options").andExpect { status { isOk() } }.andReturn().response.contentAsString)
        assertThat(options.get("maxAmount").decimalValue()).isEqualByComparingTo("500000000")
        assertThat(options.get("termOptions").toList().map { it.asInt() }).contains(72)
        val products = apiJson(mvc.get("/api/v1/products").andExpect { status { isOk() } }.andReturn().response.contentAsString)
        for (product in products) {
            val terms = product.get("termOptions").toList().map { it.asInt() }
            assertThat(terms).contains(product.get("minTermMonths").asInt(), product.get("maxTermMonths").asInt())
            assertThat(terms).allMatch { it in product.get("minTermMonths").asInt()..product.get("maxTermMonths").asInt() }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [59, 72])
    fun `подбор сохраняет точный запрошенный срок в пределах продукта`(months: Int) {
        val response = mvc.post("/api/v1/products/recommendations") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"purpose":"EQUIPMENT","amount":20000000,"termMonths":$months}"""
        }.andExpect { status { isOk() } }.andReturn().response
        val items = apiJson(response.contentAsString).get("items")
        val investment = items.first { it.get("product").get("code").asString() == "INVESTMENT" }
        assertThat(investment.get("termMonths").asInt()).isEqualTo(months)
    }

    @Test fun `сервер проверяет верхнюю границу суммы даже при обходе интерфейса`() {
        for ((amount, status) in listOf("500000000" to 200, "500000001" to 400)) {
            val response = mvc.post("/api/v1/products/recommendations") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"purpose":"EQUIPMENT","amount":$amount,"termMonths":72}"""
            }.andReturn().response
            assertThat(response.status).isEqualTo(status)
        }
    }
}
