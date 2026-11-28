package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.contract.Contract
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.ProductRepository
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class BankQueryTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var assessments: CreditDecisionRepository
    @Autowired private lateinit var sourceResults: SourceResultRepository
    @Autowired private lateinit var contracts: ContractRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var products: ProductRepository
    private val prefix = "BQ-${UUID.randomUUID().toString().take(8)}"

    @Test
    fun `очередь сохраняет группы поиск мои заявки флаги и срок от события статуса`() {
        val mine = create(ApplicationStatus.MANUAL_REVIEW, "mine")
        val other = create(ApplicationStatus.MANUAL_REVIEW, "other")
        val pipeline = create(ApplicationStatus.SCORING, "pipeline")
        val client = create(ApplicationStatus.INFO_REQUESTED, "client")
        val closed = create(ApplicationStatus.REJECTED, "closed")
        val draft = create(ApplicationStatus.DRAFT, "draft")
        val analyst = users.findByLogin("analyst")!!
        val head = users.findByLogin("head")!!
        val now = OffsetDateTime.now()
        jdbc.sql("update applications set assignee_id = :user, updated_at = :at where id = :id")
            .param("user", analyst.id).param("at", now.minusMinutes(1)).param("id", mine).update()
        jdbc.sql("update applications set assignee_id = :user, updated_at = :at where id = :id")
            .param("user", head.id).param("at", now).param("id", other).update()
        val since = OffsetDateTime.parse("2020-01-01T10:00:00Z")
        val app = applications.findById(mine)!!
        jdbc.sql("""
            insert into application_events (application_id, company_id, type, from_status, to_status, actor_type, payload, created_at)
            values (:id, :company, 'STATUS_CHANGED', 'SCORING', 'MANUAL_REVIEW', 'SYSTEM', '{}'::jsonb, :at)
        """).param("id", mine).param("company", app.companyId).param("at", since).update()
        val flags = listOf(
            Reason("ABOVE_AUTO_LIMIT", "Лимит", "Нужен специалист"),
            Reason("UNKNOWN", "Неизвестный флаг", "Пояснение"),
            Reason("TECHNICAL", "Технический сбой", "Нужен специалист"),
        )
        for (id in listOf(mine, closed)) assessments.saveDecision(id, decision(Outcome.MANUAL_REVIEW, flags), "SYSTEM", null, null)

        val token = tokenFor("analyst")
        assertThat(queue(token).get("items").nodes().map { it.get("id").asString() }).containsExactly(mine.toString())
        val all = queue(tokenFor("head"))
        val rows = all.get("items").nodes()
        assertThat(rows.map { it.get("id").asString() }).containsExactly(
            other.toString(), mine.toString(), closed.toString(), client.toString(), pipeline.toString(),
        )
        assertThat(rows.map { it.get("id").asString() }).doesNotContain(draft.toString())
        val byId = rows.associateBy { it.get("id").asString() }
        assertThat(byId[mine.toString()]!!.get("flags").nodes().map { it.asString() })
            .containsExactly("Сумма выше авто-лимита", "Техническая ошибка")
        assertThat(byId[closed.toString()]!!.get("flags").nodes()).isEmpty()
        assertThat(byId[mine.toString()]!!.get("slaOverdue").asBoolean()).isTrue()
        assertThat(byId[mine.toString()]!!.get("slaRemainingMinutes").asLong()).isNegative()
        assertThat(byId[other.toString()]!!.get("slaRemainingMinutes").asLong()).isPositive()
        assertThat(byId[closed.toString()]!!.get("slaRemainingMinutes").isNull).isTrue()
        assertThat(OffsetDateTime.parse(byId[mine.toString()]!!.get("slaDueAt").asString()).toInstant())
            .isEqualTo(since.plusHours(8).toInstant())
        assertThat(byId[other.toString()]!!.get("slaOverdue").asBoolean()).isFalse()
        assertThat(byId[pipeline.toString()]!!.get("group").asString()).isEqualTo("PIPELINE")
        assertThat(byId[client.toString()]!!.get("group").asString()).isEqualTo("CLIENT")
        assertThat(byId[closed.toString()]!!.get("group").asString()).isEqualTo("CLOSED")

        val filtered = queue(token, mine = true, group = "REVIEW")
        assertThat(filtered.get("items").nodes().map { it.get("id").asString() }).containsExactly(mine.toString())
        assertThat(filtered.get("counts").get("REVIEW").asInt()).isLessThan(all.get("counts").get("REVIEW").asInt())
        assertThat(filtered.get("counts").get("CLOSED").asInt()).isLessThan(all.get("counts").get("CLOSED").asInt())
        assertThat(filtered.get("total").asInt()).isEqualTo(queue(token).get("total").asInt())
        assertThat(filtered.get("total").asInt()).isEqualTo(filtered.get("counts").properties().sumOf { it.value.asInt() })
    }

    @Test
    fun `досье сохраняет источники исходное предложение решение сотрудника запрос договор и историю`() {
        val id = create(ApplicationStatus.SIGNED, "signed")
        val app = applications.findById(id)!!
        val product = products.findById(app.productId!!)!!
        val analyst = users.findByLogin("analyst")!!
        val inn = jdbc.sql("select inn from companies where id = :id").param("id", app.companyId).query(String::class.java).single()
        val taxpayer = TaxpayerData(inn, 2025, 3, listOf("УСН"), null, null, BigDecimal("100000"),
            BigDecimal.ZERO, 0, false, false, false, "MICRO")
        sourceResults.saveSource(id, SourceCode.PB, "OK", taxpayer, 12, null)
        sourceResults.saveSource(id, SourceCode.GIRBO, "UNAVAILABLE", mapOf("ignored" to true), 20, "Источник не ответил")
        sourceResults.saveSource(id, SourceCode.BKI, "NOT_FOUND", null, 10, "Кредитной истории нет")
        sourceResults.saveSource(id, SourceCode.ABS, "OK", TurnoverData(inn, true, 12, BigDecimal("800000"), null), 8, null)
        val scoringId = jdbc.sql("""
            insert into scoring_results (application_id, model_version, score, grade, pd, factors, inputs)
            values (:id, 'test-scorecard', 720, 'A', 0.015, '[]'::jsonb, '{}'::jsonb) returning id
        """).param("id", id).query(Long::class.java).single()
        val systemTerms = OfferTerms(product.code, BigDecimal("2000000"), 24, BigDecimal("22.90"), BigDecimal("105000"))
        assessments.saveDecision(id, decision(Outcome.APPROVED, offer = systemTerms), "SYSTEM", null, scoringId)
        val employeeTerms = systemTerms.copy(amount = BigDecimal("2100000"))
        val employeeDecision = assessments.saveDecision(id, decision(Outcome.COUNTER_OFFER, offer = employeeTerms),
            "EMPLOYEE", analyst.id, scoringId, "Уточнены условия")
        val offerId = assessments.saveOffer(id, employeeDecision, product.id, employeeTerms)
        assessments.setOfferState(offerId, "ACTIVE", "ACCEPTED")
        val infoId = assessments.saveInfoRequest(id, "EMPLOYEE", analyst.id, InfoRequestDraft("SPECIALIST_QUESTION", "Пришлите ОФР", listOf("ОФР")))
        assessments.answerInfoRequest(infoId, "Отчётность приложена")
        val signedAt = OffsetDateTime.parse("2026-11-25T10:00:00Z")
        val number = "КД-$prefix"
        contracts.insertSigned(Contract(UUID.randomUUID(), id, offerId, number, "test-hash", "PEP-TEST", signedAt,
            null, null, null, null, "[]"))
        events.append(app, EventTypes.SOURCES_COLLECTED, ActorType.SYSTEM, null, null, payload = mapOf(
            "sources" to listOf(mapOf("title" to "ФНС", "status" to "OK"), mapOf("title" to "БКИ", "status" to "NOT_FOUND")),
        ))
        events.append(app, EventTypes.CONTRACT_SIGNED, ActorType.CLIENT, app.applicantId, "Клиент", payload = mapOf("contractNumber" to number))
        events.append(app, EventTypes.STATUS_CHANGED, ActorType.EMPLOYEE, analyst.id, analyst.fullName,
            ApplicationStatus.MANUAL_REVIEW, ApplicationStatus.COUNTER_OFFER, mapOf("message" to "Условия уточнены"))
        jdbc.sql("update companies set registry_synced_at = null where id = :id").param("id", app.companyId).update()

        val dossier = dossier(tokenFor("head"), id)

        assertThat(dossier.get("application").get("productCode").asString()).isEqualTo(product.code)
        assertThat(dossier.get("application").get("productName").asString()).isEqualTo(product.name)
        assertThat(dossier.get("taxpayer").get("inn").asString()).isEqualTo(inn)
        assertThat(dossier.get("statements").isNull).isTrue()
        assertThat(dossier.get("creditReport").isNull).isTrue()
        assertThat(dossier.get("turnover").get("averageMonthlyCredit").decimalValue()).isEqualByComparingTo("800000")
        assertThat(dossier.get("sources").nodes().map { it.get("statusTitle").asString() })
            .containsExactly("получены", "недоступен", "нет данных", "получены")
        assertThat(dossier.get("scoring").get("score").asInt()).isEqualTo(720)
        assertThat(dossier.get("scoring").get("grade").asString()).isEqualTo("A")
        assertThat(dossier.get("decisions").nodes().map { it.get("decidedBy").asString() }).containsExactly("SYSTEM", "EMPLOYEE")
        assertThat(dossier.get("decisions").get(1).get("employeeName").asString()).isEqualTo(analyst.fullName)
        assertThat(dossier.get("recommendedOffer").get("amount").decimalValue()).isEqualByComparingTo("2000000")
        assertThat(dossier.get("offer").get("amount").decimalValue()).isEqualByComparingTo("2100000")
        assertThat(dossier.get("offer").get("state").asString()).isEqualTo("ACCEPTED")
        assertThat(dossier.get("infoRequest").get("requestedBy").asString()).isEqualTo("Специалист")
        assertThat(dossier.get("infoRequest").get("answer").asString()).isEqualTo("Отчётность приложена")
        assertThat(dossier.get("contract").get("signatureId").asString()).isEqualTo("PEP-TEST")
        assertThat(OffsetDateTime.parse(dossier.get("contract").get("signedAt").asString()).toInstant()).isEqualTo(signedAt.toInstant())
        assertThat(dossier.get("contract").get("schedule").nodes()).isEmpty()
        val timeline = dossier.get("timeline").nodes()
        assertThat(timeline.first { it.get("type").asString() == EventTypes.SOURCES_COLLECTED }.get("description").asString())
            .isEqualTo("ФНС: получены, БКИ: нет данных")
        assertThat(timeline.first { it.get("type").asString() == EventTypes.CONTRACT_SIGNED }.get("title").asString())
            .isEqualTo("Договор $number подписан ПЭП")
        assertThat(timeline.last().get("actor").asString()).isEqualTo(analyst.fullName)
        assertThat(timeline.last().get("description").asString()).isEqualTo("Условия уточнены")
        assertThat(dossier.get("company").get("source").get("syncedAt").isNull).isFalse()

        assessments.setOfferState(offerId, "ACCEPTED", "WITHDRAWN")
        assertThat(dossier(tokenFor("head"), id).get("offer").isNull).isTrue()
    }

    @Test
    fun `действия досье зависят от статуса назначения и роли сотрудника`() {
        val id = create(ApplicationStatus.MANUAL_REVIEW, "actions")
        val token = tokenFor("analyst")
        val unassigned = dossier(token, id).get("actions")
        assertThat(unassigned.get("canAssign").asBoolean()).isTrue()
        assertThat(unassigned.get("canDecide").asBoolean()).isFalse()
        assertThat(unassigned.get("canRequestInfo").asBoolean()).isFalse()
        val actions = dossier(tokenFor("head"), id).get("actions")
        assertThat(actions.get("canAssign").asBoolean()).isTrue()
        assertThat(actions.get("canDecide").asBoolean()).isTrue()
        assertThat(actions.get("canRequestInfo").asBoolean()).isTrue()
        assertThat(actions.get("decisionLimit").isNull).isTrue()
        jdbc.sql("update applications set assignee_id = :user where id = :id")
            .param("user", users.findByLogin("analyst")!!.id).param("id", id).update()
        assertThat(dossier(token, id).get("actions").get("canAssign").asBoolean()).isFalse()
        assertThat(dossier(tokenFor("head"), id).get("actions").get("decisionLimit").isNull).isTrue()
        jdbc.sql("update applications set status = 'SIGNED' where id = :id").param("id", id).update()
        val signed = dossier(token, id).get("actions")
        assertThat(signed.get("canAssign").asBoolean()).isFalse()
        assertThat(signed.get("canDecide").asBoolean()).isFalse()
        assertThat(signed.get("canRequestInfo").asBoolean()).isFalse()
    }

    @Test
    fun `черновик и отсутствующая заявка одинаково скрыты от досье банка`() {
        val draft = create(ApplicationStatus.DRAFT, "hidden")
        val token = tokenFor("analyst")
        for (id in listOf(draft, UUID.randomUUID())) mvc.get("/api/v1/bank/applications/$id") {
            header("Authorization", "Bearer $token")
        }.andExpect { status { isNotFound() }; jsonPath("$.message") { value("Заявка не найдена") } }
    }

    private fun create(status: ApplicationStatus, suffix: String): UUID {
        val token = tokenFor("demo-coffee")
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":2000000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(apiJson(body).get("id").asString())
        jdbc.sql("update applications set number = :number, status = :status, submitted_at = now() where id = :id")
            .param("number", "$prefix-$suffix").param("status", status.name).param("id", id).update()
        return id
    }

    private fun queue(token: String, mine: Boolean = false, group: String? = null): JsonNode {
        val body = mvc.get("/api/v1/bank/applications") {
            header("Authorization", "Bearer $token")
            param("q", prefix.lowercase())
            param("mine", mine.toString())
            if (group != null) param("group", group)
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        return apiJson(body)
    }

    private fun dossier(token: String, id: UUID): JsonNode = apiJson(mvc.get("/api/v1/bank/applications/$id") {
        header("Authorization", "Bearer $token")
    }.andExpect { status { isOk() } }.andReturn().response.contentAsString)

    private fun decision(outcome: Outcome, reasons: List<Reason> = emptyList(), offer: OfferTerms? = null) =
        PolicyDecision(outcome, reasons, "Решение банка", offer, null, outcome, emptyMap())

    private fun JsonNode.nodes(): List<JsonNode> = (0 until size()).map { get(it) }
}
