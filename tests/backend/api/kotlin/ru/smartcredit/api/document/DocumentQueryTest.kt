package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.query.DocumentEvidenceQuery
import ru.smartcredit.api.document.query.DocumentNamesQuery
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportUnit
import ru.smartcredit.fns.reports.UsnLines
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

/** Проверяет доступ и актуальность чтения независимо от наличия Tesseract на хосте. */
class DocumentQueryTest : ApiTest() {
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var companies: CompanyRepository
    @Autowired private lateinit var documents: DocumentRepository
    @Autowired private lateinit var storage: DocumentStorage
    @Autowired private lateinit var assessments: CreditDecisionRepository
    @Autowired private lateinit var sourceResults: SourceResultRepository
    @Autowired private lateinit var queries: DocumentEvidenceQuery
    @Autowired private lateinit var names: DocumentNamesQuery
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `документ доступен владельцу и банку но скрыт от чужой компании и другой заявки`() {
        val owner = tokenFor("demo-market")
        val stranger = tokenFor("demo-coffee")
        val bank = tokenFor("head")
        val app = draft(owner)
        val another = draft(owner)
        val doc = document(app)
        val bytes = storage.get(doc.storageKey)
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now() where id = :id").param("id", app.id).update()

        assertThat(list(owner, app.id).single().get("id").asString()).isEqualTo(doc.id.toString())
        for (route in listOf("client", "bank")) {
            val response = mvc.get("/api/v1/$route/applications/${app.id}/documents/${doc.id}/file") {
                header("Authorization", "Bearer ${if (route == "client") owner else bank}")
            }.andExpect { status { isOk() }; content { contentType(MediaType.APPLICATION_PDF) } }
                .andReturn().response
            assertThat(response.contentAsByteArray).isEqualTo(bytes)
            assertThat(response.getHeader("Content-Disposition")).contains("attachment")
        }

        val denied = mvc.get("/api/v1/client/applications/${app.id}/documents") {
            header("Authorization", "Bearer $stranger")
        }.andExpect { status { isNotFound() } }.andReturn().response
        assertThat(apiJson(denied.contentAsString).get("message").asString()).isEqualTo("Заявка не найдена")
        for ((token, id) in listOf(stranger to app.id, owner to another.id, owner to UUID.randomUUID())) {
            val response = mvc.get("/api/v1/client/applications/$id/documents/${doc.id}/file") {
                header("Authorization", "Bearer $token")
            }.andExpect { status { isNotFound() } }.andReturn().response
            assertThat(apiJson(response.contentAsString).get("message").asString()).isEqualTo("Документ не найден")
        }
    }

    @Test
    fun `черновик и его файл скрыты от сотрудников банка до отправки`() {
        val owner = tokenFor("demo-market")
        val app = draft(owner)
        val doc = document(app)
        fun assertHidden() {
            for (login in listOf("analyst", "head")) {
                val token = tokenFor(login)
                for (path in listOf("/api/v1/bank/applications/${app.id}",
                    "/api/v1/bank/applications/${app.id}/documents/${doc.id}/file")) {
                    mvc.get(path) { header("Authorization", "Bearer $token") }.andExpect { status { isNotFound() } }
                }
                val queue = mvc.get("/api/v1/bank/applications?q=${app.number}") { header("Authorization", "Bearer $token") }
                    .andExpect { status { isOk() } }.andReturn().response.contentAsString
                assertThat(queue).doesNotContain(app.id.toString())
            }
            val history = events.listByApplication(app.id)
            assertThat(history).isNotEmpty
            assertThat(events.listSince(history.first().id - 1, null, 500).none { it.applicationId == app.id }).isTrue()
        }
        assertHidden()
        mvc.post("/api/v1/client/applications/${app.id}/cancel") { header("Authorization", "Bearer $owner") }
            .andExpect { status { isOk() } }
        assertHidden()
        mvc.get("/api/v1/client/applications/${app.id}/documents/${doc.id}/file") {
            header("Authorization", "Bearer $owner")
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `сверка перечитывает форму и ГИР БО а разрешение удаления зависит от текущего статуса`() {
        val owner = tokenFor("demo-market")
        val app = draft(owner)
        val doc = document(app)
        mvc.patch("/api/v1/client/applications/${app.id}") {
            header("Authorization", "Bearer $owner")
            header("If-Match", "0")
            contentType = MediaType.APPLICATION_JSON
            content = """{"form":{"finance":{"annualRevenue":14000000}}}"""
        }.andExpect { status { isOk() } }
        val initial = list(owner, app.id).single()
        assertThat(initial.get("canDelete").asBoolean()).isTrue()
        assertThat(initial.get("usedAsEvidence").asBoolean()).isTrue()
        assertThat(check(initial, "с выручкой, указанной в заявке").get("ok").asBoolean()).isTrue()

        val company = companies.findById(app.companyId)!!
        sourceResults.saveSource(app.id, SourceCode.GIRBO, "OK", StatementsData(company.inn,
            DocumentEvidencePolicy.latestYear(), emptyMap(), mapOf("2110" to BigDecimal("28000000"))), 1, null)
        mvc.patch("/api/v1/client/applications/${app.id}") {
            header("Authorization", "Bearer $owner")
            header("If-Match", "1")
            contentType = MediaType.APPLICATION_JSON
            content = """{"form":{"finance":{"annualRevenue":70000000}}}"""
        }.andExpect { status { isOk() } }
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now() where id = :id").param("id", app.id).update()

        val updated = list(owner, app.id).single()
        assertThat(updated.get("canDelete").asBoolean()).isFalse()
        assertThat(check(updated, "с выручкой, указанной в заявке").get("ok").asBoolean()).isFalse()
        assertThat(check(updated, "с отчётностью в ГИР БО").get("ok").asBoolean()).isFalse()
        val evidence = queries.evidence(applications.findById(app.id)!!)
        assertThat(evidence.revenue!!.documentId).isEqualTo(doc.id)
        assertThat(evidence.revenue!!.amount).isEqualByComparingTo("14000000")
        assertThat(evidence.innMismatch).isFalse()
    }

    @Test
    fun `ответ банку включает документы от момента запроса и не включает старые и чужие`() {
        val owner = tokenFor("demo-market")
        val app = draft(owner)
        val another = draft(owner)
        assessments.saveInfoRequest(app.id, "EMPLOYEE", null,
            InfoRequestDraft("DOCUMENTS_REQUIRED", "Пришлите отчётность", emptyList()))
        val since = assessments.latestInfoRequest(app.id)!!.createdAt
        document(app, "old.pdf", since.minusNanos(1000))
        document(app, "at-request.pdf", since)
        document(app, "after-request.pdf", since.plusNanos(1000))
        document(another, "another-application.pdf", since)
        jdbc.sql("update applications set status = 'INFO_REQUESTED', submitted_at = now() where id = :id").param("id", app.id).update()

        val pending = apiJson(mvc.get("/api/v1/client/applications/${app.id}") {
            header("Authorization", "Bearer $owner")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString).get("infoRequest").get("response")
        assertThat(pending.get("open").asBoolean()).isTrue()
        assertThat(pending.get("attachedDocumentCount").asInt()).isEqualTo(2)
        assertThat(pending.get("minAnswerLength").asInt()).isEqualTo(2)
        assertThat(names.uploadedFileNamesSince(app.id, since)).containsExactly("at-request.pdf", "after-request.pdf")
        mvc.post("/api/v1/client/applications/${app.id}/info-response") {
            header("Authorization", "Bearer $owner")
            contentType = MediaType.APPLICATION_JSON
            content = """{"answer":""}"""
        }.andExpect { status { isOk() } }

        val answered = assessments.latestInfoRequest(app.id)!!
        assertThat(answered.state).isEqualTo("ANSWERED")
        assertThat(answered.answer).isEqualTo("Приложены документы: at-request.pdf, after-request.pdf")
        assertThat(applications.findById(app.id)!!.status.name).isEqualTo("CHECKING")
    }

    @Test
    fun `аналитику нужны назначение и отдельный grant а отзыв блокирует следующий запрос и пишет аудит`() {
        val owner = tokenFor("demo-market")
        val analyst = tokenFor("analyst")
        val head = tokenFor("head")
        val app = draft(owner)
        val doc = document(app)
        val analystId = jdbc.sql("select id from users where login = 'analyst'").query(UUID::class.java).single()
        val route = "/api/v1/bank/applications/${app.id}/documents/${doc.id}/file"
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now(), assignee_id = :user where id = :id")
            .param("id", app.id).param("user", analystId).update()
        mvc.get(route) { header("Authorization", "Bearer $analyst") }.andExpect { status { isNotFound() } }
        fun grant(enabled: Boolean) {
            mvc.put("/api/v1/bank/applications/${app.id}/documents/access/$analystId") {
                header("Authorization", "Bearer $head")
                contentType = MediaType.APPLICATION_JSON
                content = """{"enabled":$enabled}"""
            }.andExpect { status { isOk() } }
        }
        grant(true)
        val response = mvc.get(route) { header("Authorization", "Bearer $analyst") }
            .andExpect { status { isOk() }; header { string("Cache-Control", "no-store") } }.andReturn().response
        assertThat(response.contentAsByteArray).isEqualTo(storage.get(doc.storageKey))
        // Even an existing grant does not expose an application that has never been submitted.
        jdbc.sql("update applications set submitted_at = null where id = :id").param("id", app.id).update()
        mvc.get(route) { header("Authorization", "Bearer $analyst") }.andExpect { status { isNotFound() } }
        jdbc.sql("update applications set submitted_at = now() where id = :id").param("id", app.id).update()
        grant(false)
        mvc.get(route) { header("Authorization", "Bearer $analyst") }.andExpect { status { isNotFound() } }
        val audit = jdbc.sql("select result from document_read_audit where document_id = :doc and user_id = :user order by id")
            .param("doc", doc.id).param("user", analystId).query(String::class.java).list()
        assertThat(audit).containsExactly("DENIED", "ALLOWED", "DENIED", "DENIED")
    }

    private fun draft(token: String): Application {
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        return applications.findById(UUID.fromString(apiJson(response.contentAsString).get("id").asString()))!!
    }

    private fun document(
        app: Application,
        name: String = "declaration.pdf",
        createdAt: OffsetDateTime = OffsetDateTime.now(),
    ): StoredDocument {
        val id = UUID.randomUUID()
        val bytes = "PDF fixture for document reading $id".toByteArray()
        val doc = StoredDocument(id, app.id, app.companyId, app.applicantId, name, "application/pdf",
            bytes.size.toLong(), id.toString().replace("-", "").repeat(2), "${app.id}/$id.pdf", DocumentStatus.RECOGNIZED,
            RecognitionMethod.PDF_TEXT, ReportKind.USN_DECLARATION, companies.findById(app.companyId)!!.inn,
            DocumentEvidencePolicy.latestYear(), ReportUnit.RUB, mapOf(UsnLines.INCOME_YEAR to BigDecimal("14000000")),
            1, null, createdAt)
        storage.put(doc.storageKey, bytes)
        documents.insert(doc)
        return doc
    }

    private fun list(token: String, id: UUID): List<JsonNode> {
        val response = mvc.get("/api/v1/client/applications/$id/documents") {
            header("Authorization", "Bearer $token")
        }.andExpect { status { isOk() } }.andReturn().response
        val array = apiJson(response.contentAsString)
        return (0 until array.size()).map { array.get(it) }
    }

    private fun check(document: JsonNode, text: String): JsonNode {
        val checks = document.get("checks")
        return (0 until checks.size()).map { checks.get(it) }.single { it.get("text").asString().contains(text) }
    }
}
