package ru.smartcredit.api.inperson

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.FakeRegistry
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.RegistryNotFoundException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.registry.CompanyRegistry
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.TaxpayerId
import java.util.UUID

class InPersonRegistryTest : ApiTest() {
    @MockitoBean private lateinit var source: RegistryClient
    @MockitoSpyBean private lateinit var registry: CompanyRegistry
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `lookup returns only public meeting fields and an absent representative stays absent`() {
        val inn = company("770610001")
        Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn).copy(head = null))
        val result = lookup(inn).andExpect { status { isOk() } }.andReturn().response
        val card = mapper.readTree(result.contentAsByteArray)
        assertThat(card.propertyNames()).containsExactlyInAnyOrder("inn", "name", "kind", "ogrn", "representativeName", "active")
        assertThat(card["inn"].asString()).isEqualTo(inn)
        assertThat(card["name"].asString()).isEqualTo("ООО \"ТЕСТ\"")
        assertThat(card["kind"].asString()).isEqualTo("UL")
        assertThat(card["representativeName"].isNull).isTrue()
        assertThat(card["active"].asBoolean()).isTrue()
        assertThat(result.getHeader("Cache-Control")).contains("no-store")
    }

    @Test
    fun `only an explicit refresh queries an incomplete representative and the verified name is reused on save`() {
        val inn = company("770610052")
        val complete = FakeRegistry.extract(inn)
        Mockito.`when`(source.extract(inn))
            .thenReturn(complete.copy(head = PersonName("Тестов", " ")))
            .thenThrow(SourceUnavailableException("EGRUL", "timeout"))
            .thenReturn(complete)

        val first = lookup(inn).andExpect { status { isOk() } }.andReturn().response
        assertThat(mapper.readTree(first.contentAsByteArray)["representativeName"].isNull).isTrue()
        lookup(inn, refreshRepresentative = true).andExpect { status { isServiceUnavailable() } }
        val cached = lookup(inn).andExpect { status { isOk() } }.andReturn().response
        assertThat(cached.contentAsByteArray).isEqualTo(first.contentAsByteArray)
        lookup(inn, refreshRepresentative = true).andExpect { jsonPath("$.representativeName") { value(complete.head!!.full) } }
        lookup(inn, refreshRepresentative = true).andExpect { jsonPath("$.representativeName") { value(complete.head!!.full) } }
        create(inn).andExpect { status { isOk() } }
        Mockito.verify(source, Mockito.times(3)).extract(inn)
    }

    @Test
    fun `registry absence on refresh invalidates the previously active company`() {
        val inn = company("770610053")
        Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn).copy(head = null))
            .thenThrow(RegistryNotFoundException("EGRUL", inn))
        lookup(inn).andExpect { status { isOk() } }
        lookup(inn, refreshRepresentative = true).andExpect { jsonPath("$.code") { value("REGISTRY_NOT_FOUND") } }
        lookup(inn).andExpect { jsonPath("$.code") { value("REGISTRY_NOT_FOUND") } }
        Mockito.verify(source, Mockito.times(3)).extract(inn)
    }

    @Test
    fun `missing or incomplete name cannot be compared and a direct POST is blocked`() {
        val heads = listOf(null, PersonName("Тестов", " "), PersonName("—", "Иван"), PersonName("  ", "  ", "Иванович"))
        for ((index, head) in heads.withIndex()) {
            val inn = company("77061002$index")
            Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn).copy(head = head))
            create(inn).andExpect {
                status { isUnprocessableContent() }
                jsonPath("$.code") { value("REPRESENTATIVE_NAME_MISSING") }
            }
            val card = lookup(inn).andExpect { status { isOk() } }.andReturn().response
            assertThat(mapper.readTree(card.contentAsByteArray)["representativeName"].isNull).isTrue()
            assertThat(saved(inn)).isZero()
        }
    }

    @Test
    fun `agent confirms only the name match and a patronymic is optional`() {
        val inn = company("770610030")
        val key = UUID.randomUUID()
        create(inn, key, checked = false).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("PASSPORT_CHECK_REQUIRED") }
            jsonPath("$.message") { value("Подтвердите, что ФИО из реестра совпадает с ФИО в паспорте клиента") }
        }
        Mockito.verifyNoInteractions(source)
        assertThat(saved(inn)).isZero()
        val entry = FakeRegistry.extract(inn).copy(head = PersonName(" Тестов ", "Иван"))
        Mockito.`when`(source.extract(inn)).thenReturn(entry)
        lookup(inn).andExpect { jsonPath("$.representativeName") { value("Тестов Иван") } }
        val created = create(inn, key).andExpect { status { isOk() } }.andReturn().response
        Mockito.doReturn(entry.copy(head = null)).`when`(registry).recentExtract(inn)
        val replay = create(inn, key).andExpect { status { isOk() } }.andReturn().response
        assertThat(mapper.readTree(replay.contentAsByteArray)["id"]).isEqualTo(mapper.readTree(created.contentAsByteArray)["id"])
        create(inn).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("REPRESENTATIVE_NAME_MISSING") } }
        assertThat(saved(inn)).isOne()
    }

    @Test
    fun `GET followed by POST uses one lookup and a committed draft can be replayed during outage`() {
        val inn = TaxpayerId.completeEntrepreneur("7706100002")
        val key = UUID.randomUUID()
        val found = FakeRegistry.extract(inn)
        Mockito.`when`(source.extract(inn)).thenAnswer {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
            found
        }
        lookup(inn).andExpect {
            status { isOk() }
            jsonPath("$.kind") { value("IP") }
            jsonPath("$.representativeName") { value(found.head!!.full) }
        }
        val first = create(inn, key).andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        Mockito.verify(source, Mockito.times(1)).extract(inn)
        Mockito.clearInvocations(registry)
        Mockito.doThrow(SourceUnavailableException("EGRUL", "timeout")).`when`(source).extract(inn)
        val replay = create(inn, key).andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        assertThat(mapper.readTree(replay)["id"]).isEqualTo(mapper.readTree(first)["id"])
        Mockito.verifyNoInteractions(registry)
        assertThat(saved(inn)).isEqualTo(1L)
    }

    @Test
    fun `direct POST consults registry outside the transaction and retries a missing or unavailable result`() {
        val inn = company("770610003")
        val key = UUID.randomUUID()
        Mockito.`when`(source.extract(inn)).thenAnswer {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
            throw RegistryNotFoundException("EGRUL", inn)
        }.thenThrow(SourceUnavailableException("EGRUL", "timeout")).thenReturn(FakeRegistry.extract(inn))
        create(inn, key).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("REGISTRY_NOT_FOUND") } }
        assertThat(saved(inn)).isZero()
        create(inn, key).andExpect { status { isServiceUnavailable() }; jsonPath("$.code") { value("REGISTRY_UNAVAILABLE") } }
        assertThat(saved(inn)).isZero()
        create(inn, key).andExpect { status { isOk() } }
        assertThat(saved(inn)).isEqualTo(1L)
        Mockito.verify(source, Mockito.times(3)).extract(inn)
    }

    @Test
    fun `terminated or liquidating business can be identified but cannot receive a new draft`() {
        for ((offset, status) in listOf(EntityStatus.TERMINATED, EntityStatus.LIQUIDATING).withIndex()) {
            val inn = company("77061001$offset")
            Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn).copy(status = status))
            lookup(inn).andExpect { status { isOk() }; jsonPath("$.active") { value(false) } }
            create(inn).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("COMPANY_NOT_ACTIVE") } }
            assertThat(saved(inn)).isZero()
            Mockito.verify(source, Mockito.times(1)).extract(inn)
        }
    }

    @Test
    fun `invalid inn and unauthorized callers never trigger a provider lookup`() {
        val inn = company("770610005")
        lookup("123").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("BAD_INN") } }
        create("123").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("BAD_INN") } }
        mvc.get("/api/v1/sales/company-lookup") { param("inn", inn) }.andExpect { status { isUnauthorized() } }
        for (login in listOf("demo-coffee", "analyst")) {
            val bearer = tokenFor(login)
            lookup(inn, bearer).andExpect { status { isForbidden() } }
            create(inn, token = bearer).andExpect { status { isForbidden() } }
        }
        Mockito.verifyNoInteractions(source)
        assertThat(saved(inn)).isZero()
    }

    @Test
    fun `lookup distinguishes absence from a mismatched source response and an outage`() {
        val inn = company("770610006")
        Mockito.`when`(source.extract(inn))
            .thenThrow(RegistryNotFoundException("EGRUL", inn))
            .thenReturn(FakeRegistry.extract(company("770610007")))
            .thenThrow(SourceUnavailableException("EGRUL", "timeout"))
            .thenReturn(FakeRegistry.extract(inn))
        lookup(inn).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("REGISTRY_NOT_FOUND") } }
        lookup(inn).andExpect { status { isServiceUnavailable() }; jsonPath("$.code") { value("REGISTRY_UNAVAILABLE") } }
        lookup(inn).andExpect { status { isServiceUnavailable() }; jsonPath("$.code") { value("REGISTRY_UNAVAILABLE") } }
        lookup(inn).andExpect { status { isOk() } }
        assertThat(saved(inn)).isZero()
    }

    @Test
    fun `direct purchaser POST validates all monetary and item fields and denies a passport attestation`() {
        val inn = company("770610050")
        val order = InPersonPurchaseOrder("Комплект оборудования", "1250000.00".toBigDecimal(), "250000".toBigDecimal())
        val key = UUID.randomUUID()
        create(inn, key, checked = true, order = order).andExpect { status { isBadRequest() }; jsonPath("$.code") { value("UNEXPECTED_PASSPORT_CHECK") } }
        val invalid = listOf(
            order.copy(item = " ") to "BAD_ORDER_ITEM",
            order.copy(item = "а".repeat(301)) to "BAD_ORDER_ITEM",
            order.copy(price = 0.toBigDecimal()) to "BAD_ORDER_PRICE",
            order.copy(price = "1.001".toBigDecimal()) to "BAD_ORDER_PRICE",
            order.copy(price = "10000000000000000".toBigDecimal()) to "BAD_ORDER_PRICE",
            order.copy(ownContribution = "-0.01".toBigDecimal()) to "BAD_ORDER_CONTRIBUTION",
            order.copy(ownContribution = "0.001".toBigDecimal()) to "BAD_ORDER_CONTRIBUTION",
            order.copy(ownContribution = order.price) to "BAD_ORDER_CONTRIBUTION",
            order.copy(ownContribution = "1500000".toBigDecimal()) to "BAD_ORDER_CONTRIBUTION",
            order.copy(ownContribution = "240000".toBigDecimal()) to "ORDER_AMOUNT_MISMATCH",
        )
        for ((details, code) in invalid) create(inn, key, checked = false, order = details).andExpect {
            status { isBadRequest() }; jsonPath("$.code") { value(code) }
        }
        assertThat(saved(inn)).isZero()
        Mockito.verifyNoInteractions(source)
        Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn).copy(head = null))
        lookup(inn).andExpect { status { isOk() } }
        create(inn, key, checked = false, order = order).andExpect {
            status { isOk() }; jsonPath("$.purchaseOrder.item") { value(order.item) }
        }
        Mockito.verify(source).extract(inn)
        assertThat(saved(inn)).isOne()
    }

    @Test
    fun `both meeting roles must describe a custom purpose and its text leads the accepted application`() {
        val inn = "0199100220"
        val buyerOrder = InPersonPurchaseOrder("Холодильная витрина", 1_000_000.toBigDecimal(), 0.toBigDecimal())
        val client = tokenFor("demo-metal")
        Mockito.`when`(source.extract(inn)).thenReturn(FakeRegistry.extract(inn))
        for (order in listOf(null, buyerOrder)) {
            val checked = order == null
            create(inn, checked = checked, order = order, purpose = Purpose.OTHER, description = "  ").andExpect {
                status { isBadRequest() }; jsonPath("$.code") { value("PURPOSE_DESCRIPTION_REQUIRED") }
            }
            val text = "Переоборудовать лабораторию\nи установить вентиляцию"
            val response = create(inn, checked = checked, order = order, purpose = Purpose.OTHER, description = text)
                .andExpect { status { isOk() }; jsonPath("$.description") { value(text) } }.andReturn().response
            val draftId = mapper.readTree(response.contentAsByteArray)["id"].asString()
            val accepted = mvc.post("/api/v1/client/possible-applications/$draftId/accept") {
                header("Authorization", "Bearer $client")
            }.andExpect { status { isOk() } }.andReturn().response
            val applicationId = UUID.fromString(mapper.readTree(accepted.contentAsByteArray)["applicationId"].asString())
            val description = jdbc.sql("select purpose_description from applications where id=:id and purpose='OTHER'")
                .param("id", applicationId).query(String::class.java).single()
            if (order == null) assertThat(description).isEqualTo(text)
            else assertThat(description).startsWith("$text\n").contains(order.item, "1000000.00 ₽", "0.00 ₽")
        }
    }

    @Test
    fun `purchaser POST requires the agent role and a verified active company`() {
        val inn = company("770610051")
        val order = InPersonPurchaseOrder("Закупка для офиса", 1_000_000.toBigDecimal(), 0.toBigDecimal())
        for (login in listOf("demo-coffee", "analyst")) {
            create(inn, token = tokenFor(login), checked = false, order = order).andExpect { status { isForbidden() } }
        }
        Mockito.verifyNoInteractions(source)
        Mockito.`when`(source.extract(inn)).thenThrow(RegistryNotFoundException("EGRUL", inn))
            .thenThrow(SourceUnavailableException("EGRUL", "timeout"))
            .thenReturn(FakeRegistry.extract(inn).copy(status = EntityStatus.TERMINATED))
        create(inn, checked = false, order = order).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("REGISTRY_NOT_FOUND") } }
        create(inn, checked = false, order = order).andExpect { status { isServiceUnavailable() }; jsonPath("$.code") { value("REGISTRY_UNAVAILABLE") } }
        create(inn, checked = false, order = order).andExpect { status { isUnprocessableContent() }; jsonPath("$.code") { value("COMPANY_NOT_ACTIVE") } }
        assertThat(saved(inn)).isZero()
    }

    private fun lookup(inn: String, token: String = tokenFor("demo-agent"), refreshRepresentative: Boolean = false) =
        mvc.get("/api/v1/sales/company-lookup") {
            param("inn", inn)
            if (refreshRepresentative) param("refreshRepresentative", "true")
            header("Authorization", "Bearer $token")
        }

    private fun create(inn: String, key: UUID = UUID.randomUUID(), token: String = tokenFor("demo-agent"),
                       checked: Boolean = true, order: InPersonPurchaseOrder? = null,
                       purpose: Purpose = Purpose.WORKING_CAPITAL, description: String? = null) =
        mvc.post("/api/v1/sales/in-person-drafts") {
            header("Authorization", "Bearer $token")
            header("Idempotency-Key", key.toString())
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(InPersonDraftRequest(inn, checked, "EXPRESS", purpose,
                1_000_000.toBigDecimal(), 24, description = description, purchaseOrder = order))
        }

    private fun saved(inn: String) = jdbc.sql("select count(*) from in_person_drafts where inn=:inn")
        .param("inn", inn).query(Long::class.java).single()

    private fun company(firstNine: String) = TaxpayerId.completeCompany(firstNine)
}
