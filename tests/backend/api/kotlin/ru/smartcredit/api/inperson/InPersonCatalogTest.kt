package ru.smartcredit.api.inperson

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.checkout.OrderLine
import ru.smartcredit.api.product.Purpose
import java.util.UUID

class InPersonCatalogTest : ApiTest() {
    private val base = OrderLine("CNC_BASE", "Станок с ЧПУ и обязательная установка", 17_000_000.toBigDecimal(), 1)
    private val feeder = OrderLine("FEEDER", "Модуль автоматической подачи", 5_000_000.toBigDecimal(), 1)
    private val order = InPersonPurchaseOrder("Оборудование по каталогу", 22_000_000.toBigDecimal(), 2_000_000.toBigDecimal(), listOf(base, feeder))
    private val request = InPersonDraftRequest("0199100220", false, "INVESTMENT", Purpose.EQUIPMENT, 20_000_000.toBigDecimal(), 60, purchaseOrder = order)

    @Test
    fun `purchaser order transfers server priced lines to the same referral without a share link`() {
        val key = UUID.randomUUID()
        val agent = tokenFor("demo-agent")
        val client = tokenFor("demo-metal")
        val result = create(request, agent, key).andExpect {
            status { isOk() }
            jsonPath("$.purchaseOrder.items[1].unitPriceRub") { value(5000000) }
        }.andReturn().response
        val id = mapper.readTree(result.contentAsString).get("id").asString()
        create(request.copy(purchaseOrder = order.copy(items = listOf(feeder, base))), agent, key)
            .andExpect { status { isOk() }; jsonPath("$.id") { value(id) } }
        create(request.copy(passportChecked = true), agent, key).andExpect { status { isConflict() } }

        fun accept() = mvc.post("/api/v1/client/possible-applications/$id/accept") {
            header("Authorization", "Bearer $client")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        val accepted = accept()
        assertThat(accept()).isEqualTo(accepted)
        val app = mapper.readTree(accepted).get("applicationId").asString()
        mvc.get("/api/v1/client/applications/$app/order") { header("Authorization", "Bearer $client") }.andExpect {
            status { isOk() }
            jsonPath("$.order.id") { value(id) }
            jsonPath("$.order.items[0].sku") { value("CNC_BASE") }
            jsonPath("$.order.items[1].quantity") { value(1) }
            jsonPath("$.order.totalRub") { value(22000000) }
            jsonPath("$.ownFundsRub") { value(2000000) }
            jsonPath("$.order.hasInvitation") { value(false) }
        }
        mvc.post("/api/v1/sales/orders/$id/invitation") { header("Authorization", "Bearer $agent") }
            .andExpect { status { isNotFound() } }
    }

    @Test
    fun `catalog order rejects price changes missing base and forged line names`() {
        val agent = tokenFor("demo-agent")
        fun check(snapshot: InPersonPurchaseOrder) = create(request.copy(purchaseOrder = snapshot), agent)
        check(order.copy(items = listOf(base.copy(name = "Предмет по другой цене"), feeder)))
            .andExpect { status { isConflict() }; jsonPath("$.code") { value("CATALOG_CHANGED") } }
        check(order.copy(items = listOf(base.copy(unitPriceRub = 1.toBigDecimal()), feeder)))
            .andExpect { status { isConflict() }; jsonPath("$.code") { value("CATALOG_CHANGED") } }
        check(order.copy(items = listOf(feeder))).andExpect { status { isBadRequest() } }
        check(order.copy(items = listOf(base, base))).andExpect { status { isBadRequest() } }
        create(request.copy(passportChecked = true), agent).andExpect { status { isOk() } }
    }

    private fun create(request: InPersonDraftRequest, token: String, key: UUID = UUID.randomUUID()) =
        mvc.post("/api/v1/sales/in-person-drafts") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", key.toString())
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(request)
        }
}
