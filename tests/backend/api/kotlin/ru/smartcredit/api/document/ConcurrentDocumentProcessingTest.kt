package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.runtime.BackgroundJobs
import ru.smartcredit.fns.reports.ReportPdf
import ru.smartcredit.fns.reports.UsnDeclarationForm
import java.math.BigDecimal
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest(properties = ["app.runtime.asynchronous=true", "app.background.enabled=false",
    "app.conveyor.enabled=false", "app.documents.storage=filesystem"])
class ConcurrentDocumentProcessingTest : ApiTest() {
    @Autowired private lateinit var jobs: BackgroundJobs
    @Autowired private lateinit var recognizer: DocumentRecognitionHandler
    @Autowired private lateinit var documents: DocumentRepository
    @Autowired private lateinit var storage: DocumentStorage
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var tx: TransactionTemplate

    @Test
    fun `a second upload and recognition on one application keep both encrypted originals and their events`() {
        val authorization = "Bearer ${tokenFor("demo-coffee")}"
        val draft = mvc.post("/api/v1/client/applications") {
            header("Authorization", authorization)
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1000000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val app = UUID.fromString(apiJson(draft).get("id").asString())
        val endpoint = "/api/v1/client/applications/$app/documents"
        val form = UsnDeclarationForm("019910010109", "ТЕСТ", DocumentEvidencePolicy.latestYear(),
            listOf(100000L, 200000L, 300000L, 400000L), BigDecimal("6.0"))
        val firstBytes = ReportPdf.usnDeclaration(form, "ТЕСТ", "20.04.2026")
        val secondBytes = ReportPdf.usnDeclaration(form, "ТЕСТ", "21.04.2026")
        fun upload(name: String, bytes: ByteArray): UUID {
            val file = MockMultipartFile("file", name, "application/pdf", bytes)
            val response = mvc.perform(multipart(endpoint).file(file).header("Authorization", authorization))
                .andExpect(status().isAccepted).andReturn().response.contentAsString
            return UUID.fromString(apiJson(response).get("id").asString())
        }

        val first = upload("first.pdf", firstBytes)
        val firstJob = requireNotNull(jobs.claim("DOCUMENT"))
        assertThat(apiJson(firstJob.payload).get("id").asString()).isEqualTo(first.toString())
        val start = CountDownLatch(1)
        val second = Executors.newFixedThreadPool(2).use { executor ->
            val recognition = executor.submit {
                start.await()
                recognizer.execute(firstJob)
            }
            val nextUpload = executor.submit<UUID> {
                start.await()
                upload("second.pdf", secondBytes)
            }
            start.countDown()
            recognition.get(15, TimeUnit.SECONDS)
            nextUpload.get(15, TimeUnit.SECONDS)
        }
        assertThat(second).isNotEqualTo(first)
        val secondJob = requireNotNull(jobs.claim("DOCUMENT"))
        assertThat(apiJson(secondJob.payload).get("id").asString()).isEqualTo(second.toString())
        recognizer.execute(secondJob)

        for ((id, bytes) in mapOf(first to firstBytes, second to secondBytes)) {
            val stored = requireNotNull(documents.findById(id))
            assertThat(stored.status).isEqualTo(DocumentStatus.RECOGNIZED)
            assertThat(jobs.state("document:$id")).isEqualTo("DONE")
            assertThat(storage.get(stored.storageKey)).isNotEqualTo(bytes)
            val original = mvc.get("$endpoint/$id/file") { header("Authorization", authorization) }
                .andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
            assertThat(original).isEqualTo(bytes)
            val events = jdbc.sql("""select type from application_events
                where application_id = :app and payload->>'documentId' = :id order by id""")
                .param("app", app).param("id", id.toString()).query(String::class.java).list()
            assertThat(events).containsExactly("DOCUMENT_UPLOADED", "DOCUMENT_RECOGNIZED")
        }
    }

    @Test
    fun `ownership is checked at acknowledgement even when the transaction started before expiry`() {
        val kind = "TEST-${UUID.randomUUID()}"
        val id = jobs.enqueue(kind, kind, "{}")
        val job = requireNotNull(jobs.claim(kind))
        tx.executeWithoutResult {
            // The transaction timestamp precedes expiry, as when a worker waited on the application.
            jdbc.sql("update background_jobs set lease_until = clock_timestamp() where id = :id")
                .param("id", id).update()
            assertThat(jobs.complete(job) { error("Expired worker committed a business write") }).isFalse()
            assertThat(jobs.heartbeat(job)).isFalse()
        }
        val newOwner = requireNotNull(jobs.claim(kind))
        assertThat(newOwner.token).isNotEqualTo(job.token)
        assertThat(jobs.complete(newOwner)).isTrue()
    }

    companion object {
        @JvmField @TempDir var directory: Path? = null

        @JvmStatic @DynamicPropertySource
        fun paths(registry: DynamicPropertyRegistry) {
            registry.add("app.documents.dir") { requireNotNull(directory).resolve("documents").toString() }
            registry.add("app.documents.master-key-file") { requireNotNull(directory).resolve("keys/master").toString() }
        }
    }
}
