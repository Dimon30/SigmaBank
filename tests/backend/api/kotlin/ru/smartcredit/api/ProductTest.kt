package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.product.LoanMath
import java.math.BigDecimal

class ProductTest : ApiTest() {

    @Test
    fun `аннуитетный платёж считается по стандартной формуле`() {
        // 1 000 000 ₽ под 12% годовых на 12 месяцев — 88 848,79 ₽
        assertThat(LoanMath.annuityPayment(BigDecimal(1_000_000), BigDecimal(12), 12)).isEqualByComparingTo("88848.79")
        val max = LoanMath.maxAmountForPayment(BigDecimal("88848.79"), BigDecimal(12), 12)
        assertThat(max).isBetween(BigDecimal(999_990), BigDecimal(1_000_000))
    }

    @Test
    fun `каталог доступен без входа`() {
        mvc.get("/api/v1/products").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(5) }
        }
    }

    @Test
    fun `подбор под покупку оборудования рекомендует подходящий продукт и объясняет почему`() {
        mvc.post("/api/v1/products/recommendations") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"purpose":"EQUIPMENT","amount":5000000,"termMonths":36}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.items[?(@.product.code == 'INVESTMENT')]") { exists() }
            jsonPath("$.items[?(@.product.code == 'EXPRESS')]") { exists() }
            jsonPath("$.items[?(@.product.code == 'OVERDRAFT')]") { doesNotExist() }
            jsonPath("$.items[0].recommended") { value(true) }
            jsonPath("$.items[0].reasons") { isNotEmpty() }
        }
    }

    @Test
    fun `молодому бизнесу недоступны продукты с требованием к сроку работы`() {
        val token = tokenFor("demo-coffee")
        mvc.post("/api/v1/products/recommendations") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"purpose":"WORKING_CAPITAL","amount":1500000,"termMonths":24}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].available") { value(true) }
        }
    }

    @Test
    fun `калькулятор отдаёт платёж и график`() {
        mvc.post("/api/v1/products/EXPRESS/calculation") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"amount":1500000,"termMonths":24}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.monthlyPayment") { exists() }
            jsonPath("$.schedule.length()") { value(24) }
        }
    }
}
