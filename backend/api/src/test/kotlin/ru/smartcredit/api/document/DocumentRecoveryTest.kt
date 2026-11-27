package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doAnswer
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.reset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.usecase.DocumentService
import ru.smartcredit.api.document.usecase.DocumentDeletionService
import java.io.IOException
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DocumentRecoveryTest : ApiTest() {
    @Autowired private lateinit var service: DocumentService
    @Autowired private lateinit var deletion: DocumentDeletionService
    @Autowired private lateinit var documents: DocumentRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var users: UserRepository
    @MockitoSpyBean private lateinit var events: EventRepository
    @Autowired private lateinit var tasks: DocumentFileTasks
    @Autowired private lateinit var cleanup: DocumentFileCleanup
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var tx: TransactionTemplate
    @Autowired private lateinit var props: AppProperties
    @MockitoSpyBean private lateinit var storage: DocumentStorage

    private fun draft(): Pair<Application, CurrentUser> {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer ${tokenFor("demo-market")}")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val app = applications.findById(UUID.fromString(apiJson(body).get("id").asString()))!!
        val owner = users.findByLogin("demo-market")!!
        return app to CurrentUser(owner.id, owner.role, owner.companyId, owner.fullName)
    }

    private fun document(app: Application, user: CurrentUser): StoredDocument {
        val id = UUID.randomUUID()
        val bytes = "document $id".toByteArray()
        val doc = StoredDocument(id, app.id, app.companyId, user.id, "report.pdf", "application/pdf", bytes.size.toLong(),
            id.toString(), "${app.id}/$id.pdf", DocumentStatus.UNRECOGNIZED, null, null, null, null, null,
            emptyMap(), null, null, OffsetDateTime.now())
        documents.insert(doc)
        storage.put(doc.storageKey, bytes)
        return doc
    }

    private fun due(key: String) {
        jdbc.sql("update document_file_tasks set available_at = now() - interval '1 second' where storage_key = :key")
            .param("key", key).update()
    }
    private fun count(key: String) = jdbc.sql("select count(*) from document_file_tasks where storage_key = :key")
        .param("key", key).query(Long::class.java).single()

    @Test
    fun `сбой удаления оставляет долговечную задачу и повтор не дублирует историю`() {
        val (app, user) = draft()
        val doc = document(app, user)
        val before = events.listByApplication(app.id).size
        doAnswer { throw IOException("Хранилище недоступно") }.`when`(storage).delete(doc.storageKey)
        deletion.delete(user, app.id, doc.id)
        assertThat(documents.findById(doc.id)).isNull()
        assertThat(events.listByApplication(app.id)).hasSize(before + 1)
        assertThat(count(doc.storageKey)).isEqualTo(1)
        assertThat(storage.get(doc.storageKey)).isNotEmpty()
        reset(storage)
        due(doc.storageKey)
        cleanup.drain()
        assertThat(count(doc.storageKey)).isZero()
        assertThatThrownBy { storage.get(doc.storageKey) }.isInstanceOf(java.nio.file.NoSuchFileException::class.java)
        cleanup.drain()
        assertThat(events.listByApplication(app.id)).hasSize(before + 1)
    }

    @Test
    fun `откат внешней транзакции сохраняет файл документ и историю`() {
        val (app, user) = draft()
        val doc = document(app, user)
        val before = events.listByApplication(app.id)
        assertThatThrownBy {
            tx.executeWithoutResult {
                deletion.delete(user, app.id, doc.id)
                throw IllegalStateException("Откат команды")
            }
        }.isInstanceOf(IllegalStateException::class.java)
        assertThat(documents.findById(doc.id)).isNotNull()
        assertThat(storage.get(doc.storageKey)).isNotEmpty()
        assertThat(count(doc.storageKey)).isZero()
        assertThat(events.listByApplication(app.id)).isEqualTo(before)
    }

    @Test
    fun `очистка переживает остановку загрузки и позднюю запись но сохраняет закреплённый файл`() {
        val key = "recovery/${UUID.randomUUID()}.pdf"
        tasks.stageUpload(key)
        storage.put(key, byteArrayOf(1))
        due(key)
        cleanup.drain()
        assertThat(count(key)).isZero()
        storage.put(key, byteArrayOf(2))
        assertThatThrownBy { tasks.keepUpload(key) }.isInstanceOf(ApiException::class.java)
        cleanup.discardUpload(key)
        assertThatThrownBy { storage.get(key) }.isInstanceOf(java.nio.file.NoSuchFileException::class.java)
        val (app, user) = draft()
        val doc = document(app, user)
        cleanup.discardUpload(doc.storageKey)
        tasks.enqueueDeletion(doc.storageKey)
        cleanup.drain()
        assertThat(count(doc.storageKey)).isZero()
        assertThat(storage.get(doc.storageKey)).isNotEmpty()
    }

    @Test
    fun `смена статуса во время загрузки не прикрепляет файл и очищает запись`() {
        val (app, user) = draft()
        var key = ""
        doAnswer { invocation ->
            key = invocation.getArgument(0)
            invocation.callRealMethod()
            jdbc.sql("update applications set status = 'MANUAL_REVIEW' where id = :id").param("id", app.id).update()
        }.`when`(storage).put(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any<ByteArray>() ?: byteArrayOf())
        try {
            assertThatThrownBy { service.upload(user, app.id, "report.pdf", "%PDF-${UUID.randomUUID()}".toByteArray()) }
                .isInstanceOf(ApiException::class.java).hasMessageContaining("Документы можно приложить")
        } finally { reset(storage) }
        assertThat(documents.listByApplication(app.id)).isEmpty()
        assertThat(events.listByApplication(app.id).none { it.type == EventTypes.DOCUMENT_UPLOADED }).isTrue()
        assertThat(count(key)).isZero()
        assertThatThrownBy { storage.get(key) }.isInstanceOf(java.nio.file.NoSuchFileException::class.java)
    }

    @Test
    fun `ошибка истории откатывает загрузку и повтор сохраняет один документ`() {
        val (app, user) = draft()
        val bytes = "%PDF-${UUID.randomUUID()}".toByteArray()
        val before = events.listByApplication(app.id)
        doAnswer { invocation ->
            invocation.callRealMethod()
            throw IllegalStateException("Не удалось сохранить историю")
        }.`when`(events).append(eq(app) ?: app, eq(EventTypes.DOCUMENT_UPLOADED) ?: "", any<ActorType>() ?: ActorType.CLIENT,
            any(), any(), any(), any(), any<Map<String, Any?>>() ?: emptyMap())
        try {
            assertThatThrownBy { service.upload(user, app.id, "report.pdf", bytes) }
                .isInstanceOf(IllegalStateException::class.java).hasMessage("Не удалось сохранить историю")
        } finally { reset(events) }
        assertThat(documents.listByApplication(app.id)).isEmpty()
        assertThat(events.listByApplication(app.id)).isEqualTo(before)
        val recovered = service.upload(user, app.id, "report.pdf", bytes)
        assertThat(service.upload(user, app.id, "report.pdf", bytes).id).isEqualTo(recovered.id)
        assertThat(documents.listByApplication(app.id)).hasSize(1)
        assertThat(events.listByApplication(app.id)).hasSize(before.size + 1)
        assertThat(events.listByApplication(app.id).last().actorId).isEqualTo(user.id)
    }

    @Test
    fun `частично записанный файл очищается после ошибки хранилища`() {
        val (app, user) = draft()
        var key = ""
        doAnswer { invocation ->
            key = invocation.getArgument(0)
            invocation.callRealMethod()
            throw IOException("Запись прервалась")
        }.`when`(storage).put(anyString(), any<ByteArray>() ?: byteArrayOf())
        try {
            assertThatThrownBy { service.upload(user, app.id, "report.pdf", "%PDF-${UUID.randomUUID()}".toByteArray()) }
                .isInstanceOf(IOException::class.java)
        } finally { reset(storage) }
        assertThat(documents.listByApplication(app.id)).isEmpty()
        assertThat(count(key)).isZero()
        assertThatThrownBy { storage.get(key) }.isInstanceOf(java.nio.file.NoSuchFileException::class.java)
    }

    private fun parallelUploads(app: Application, user: CurrentUser, same: Boolean): List<Result<DocumentView>> {
        val barrier = CountDownLatch(2)
        val pool = Executors.newFixedThreadPool(2)
        val common = UUID.randomUUID()
        doAnswer { invocation ->
            invocation.callRealMethod()
            barrier.countDown()
            check(barrier.await(15, TimeUnit.SECONDS))
            null
        }.`when`(storage).put(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any<ByteArray>() ?: byteArrayOf())
        try {
            return (1..2).map { n -> pool.submit<Result<DocumentView>> {
                runCatching { service.upload(user, app.id, "report.pdf", "%PDF-$common-${if (same) 0 else n}".toByteArray()) }
            } }.map { it.get(30, TimeUnit.SECONDS) }
        } finally { pool.shutdownNow(); reset(storage) }
    }

    @Test
    fun `параллельная загрузка одного файла возвращает один документ и одно событие`() {
        val (app, user) = draft()
        val results = parallelUploads(app, user, true).map { it.getOrThrow() }
        assertThat(results.map { it.id }.distinct()).hasSize(1)
        assertThat(documents.listByApplication(app.id)).hasSize(1)
        assertThat(events.listByApplication(app.id).count { it.type == EventTypes.DOCUMENT_UPLOADED }).isEqualTo(1)
        val doc = documents.listByApplication(app.id).single()
        assertThat(storage.get(doc.storageKey)).isNotEmpty()
        assertThat(count(doc.storageKey)).isZero()
    }

    @Test
    fun `параллельные разные файлы не обходят лимит документов`() {
        val (app, user) = draft()
        repeat(props.documents.maxPerApplication - 1) { document(app, user) }
        val results = parallelUploads(app, user, false)
        assertThat(results.count { it.isSuccess }).isEqualTo(1)
        assertThat((results.single { it.isFailure }.exceptionOrNull() as ApiException).code).isEqualTo("TOO_MANY_DOCUMENTS")
        assertThat(documents.listByApplication(app.id)).hasSize(props.documents.maxPerApplication)
        assertThat(events.listByApplication(app.id).count { it.type == EventTypes.DOCUMENT_UPLOADED }).isEqualTo(1)
    }
}
