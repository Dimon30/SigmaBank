package ru.smartcredit.api.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.product.ProductRepository
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.util.UUID

class ApplicationQueryTest : ApiTest() {
    @Autowired
    private lateinit var jdbc: JdbcClient

    @Autowired
    private lateinit var assessments: CreditDecisionRepository

    @Autowired
    private lateinit var products: ProductRepository

    @Test
    fun `чужая заявка не попадает в список и неотличима от несуществующей при чтении`() {
        val client = tokenFor("demo-coffee")
        val ownId = createDraft(client)
        val foreignId = createDraft(tokenFor("demo-metal"))
        val listed = mvc.get("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        val ids = mapper.readTree(listed).nodes().map { it.get("id").asString() }
        assertThat(ids).contains(ownId.toString()).doesNotContain(foreignId.toString())

        fun denied(id: UUID): JsonNode {
            val response = mvc.get("/api/v1/client/applications/$id") {
                header("Authorization", "Bearer $client")
            }.andExpect { status { isNotFound() } }.andReturn().response.contentAsString
            return mapper.readTree(response)
        }
        val foreign = denied(foreignId)
        val absent = denied(UUID.randomUUID())
        assertThat(foreign.get("code").asString()).isEqualTo(absent.get("code").asString())
        assertThat(foreign.get("message").asString()).isEqualTo("Заявка не найдена")
        assertThat(foreign.get("message").asString()).isEqualTo(absent.get("message").asString())
    }

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["SCORING", "MANUAL_REVIEW", "INFO_REQUESTED", "CANCELLED"])
    fun `сохранённое внутреннее решение не раскрывается до клиентского результата`(status: ApplicationStatus) {
        val client = tokenFor("demo-coffee")
        val id = createDraft(client)
        saveDecision(id, Outcome.MANUAL_REVIEW)
        setStatus(id, status)

        assertThat(view(client, id).get("decision").isNull).isTrue()
    }

    @Test
    fun `клиент видит итоговое решение и уникальные клиентские причины без внутренних формулировок`() {
        val client = tokenFor("demo-coffee")
        val id = createDraft(client)
        saveDecision(id, reasons = listOf(
            Reason("BANK_INTERNAL_1", "Внутреннее объяснение риска", "Первая причина для клиента"),
            Reason("BANK_INTERNAL_2", "Другая внутренняя формулировка", "Первая причина для клиента"),
            Reason("BANK_INTERNAL_3", "Внутренние вычисления", "Вторая причина для клиента"),
        ))
        setStatus(id, ApplicationStatus.APPROVED)

        val result = view(client, id)

        assertThat(result.get("decision").get("outcome").asString()).isEqualTo("APPROVED")
        assertThat(result.get("decision").get("message").asString()).isEqualTo("Клиентское объяснение решения")
        assertThat(result.get("decision").get("reasons").nodes().map { it.asString() })
            .containsExactly("Первая причина для клиента", "Вторая причина для клиента")
        assertThat(result.toString()).doesNotContain("BANK_INTERNAL", "Внутреннее объяснение риска", "Внутренние вычисления")
    }

    @Test
    fun `отозванное предложение не показывается даже когда решение уже доступно`() {
        val client = tokenFor("demo-coffee")
        val id = createDraft(client)
        val product = products.findByCode("EXPRESS")!!
        val terms = OfferTerms(product.code, BigDecimal("1500000"), 24, product.baseRate, BigDecimal("80000"))
        val decisionId = saveDecision(id, offer = terms)
        val offerId = assessments.saveOffer(id, decisionId, product.id, terms)
        jdbc.sql("update offers set state = 'WITHDRAWN' where id = :id").param("id", offerId).update()
        setStatus(id, ApplicationStatus.APPROVED)

        val result = view(client, id)

        assertThat(result.get("decision").isNull).isFalse()
        assertThat(result.get("offer").isNull).isTrue()
    }

    @Test
    fun `контрпредложение объясняет изменения условий и считает итог до округления месячного платежа`() {
        val client = tokenFor("demo-coffee")
        val id = createDraft(client)
        val requested = products.findByCode("EXPRESS")!!
        val offered = products.findByCode("WORKING_CAPITAL")!!
        val terms = OfferTerms(offered.code, BigDecimal("1000000"), 12, BigDecimal("24.40"), BigDecimal("123456.78"))
        val decisionId = saveDecision(id, Outcome.COUNTER_OFFER, offer = terms)
        assessments.saveOffer(id, decisionId, offered.id, terms)
        setStatus(id, ApplicationStatus.COUNTER_OFFER)

        val offer = view(client, id).get("offer")

        assertThat(offer.get("productCode").asString()).isEqualTo(offered.code)
        assertThat(offer.get("monthlyPayment").decimalValue()).isEqualByComparingTo("123457")
        assertThat(offer.get("totalPayment").decimalValue()).isEqualByComparingTo("1481481")
        assertThat(offer.get("overpayment").decimalValue()).isEqualByComparingTo("481481")
        assertThat(offer.get("changes").nodes().map { it.asString() }).containsExactly(
            "Сумма: 1 000 000 ₽ вместо 1 500 000 ₽",
            "Срок: 12 мес. вместо 24",
            "Продукт: ${offered.name} вместо ${requested.name}",
            "Ставка 24.4% (базовая — ${requested.baseRate.stripTrailingZeros().toPlainString()}%)",
        )
    }

    @Test
    fun `открытый запрос виден только при ожидании клиента а ответ сохраняется после возврата на проверку`() {
        val client = tokenFor("demo-coffee")
        val id = createDraft(client)
        val requestId = assessments.saveInfoRequest(id, "EMPLOYEE", null,
            InfoRequestDraft("QUESTION", "Пришлите отчётность", listOf("ОФР")))

        assertThat(view(client, id).get("infoRequest").isNull).isTrue()
        setStatus(id, ApplicationStatus.INFO_REQUESTED)
        val open = view(client, id).get("infoRequest")
        assertThat(open.get("question").asString()).isEqualTo("Пришлите отчётность")
        assertThat(open.get("requiredDocuments").nodes().map { it.asString() }).containsExactly("ОФР")
        assertThat(open.get("fromSpecialist").asBoolean()).isTrue()

        assessments.answerInfoRequest(requestId, "Документ приложен")
        setStatus(id, ApplicationStatus.CHECKING)
        val answered = view(client, id).get("infoRequest")
        assertThat(answered.get("state").asString()).isEqualTo("ANSWERED")
        assertThat(answered.get("answer").asString()).isEqualTo("Документ приложен")
    }

    private fun createDraft(token: String): UUID {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1500000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return UUID.fromString(mapper.readTree(body).get("id").asString())
    }

    private fun view(token: String, id: UUID): JsonNode {
        val body = mvc.get("/api/v1/client/applications/$id") {
            header("Authorization", "Bearer $token")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        return mapper.readTree(body)
    }

    private fun setStatus(id: UUID, status: ApplicationStatus) {
        jdbc.sql("update applications set status = :status where id = :id")
            .param("status", status.name).param("id", id).update()
    }

    private fun saveDecision(
        id: UUID,
        outcome: Outcome = Outcome.APPROVED,
        offer: OfferTerms? = null,
        reasons: List<Reason> = listOf(Reason("TEST", "Внутренняя причина", "Клиентская причина")),
    ): Long = assessments.saveDecision(id,
        PolicyDecision(outcome, reasons, "Клиентское объяснение решения", offer, null, null, emptyMap()), "SYSTEM", null, null)
    private fun JsonNode.nodes(): List<JsonNode> = (0 until size()).map { get(it) }
}
