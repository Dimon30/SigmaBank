package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.reset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.document.usecase.DocumentService
import ru.smartcredit.api.document.usecase.DocumentDeletionService
import java.time.OffsetDateTime
import java.util.UUID

/** Реальная транзакция команды; тест не оборачивает файловое хранилище в транзакцию БД. */
class DocumentCommandTransactionTest : ApiTest() {
    @Autowired private lateinit var service: DocumentService
    @Autowired private lateinit var deletion: DocumentDeletionService
    @Autowired private lateinit var documents: DocumentRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var users: UserRepository
    @MockitoSpyBean private lateinit var events: EventRepository
    @MockitoSpyBean private lateinit var storage: DocumentStorage

    @Test
    fun `ошибка события откатывает удаление документа а файл удаляется после успешного коммита`() {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer ${tokenFor("demo-market")}")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val app = applications.findById(UUID.fromString(apiJson(body).get("id").asString()))!!
        val owner = users.findByLogin("demo-market")!!
        val user = CurrentUser(owner.id, owner.role, owner.companyId, owner.fullName)
        val id = UUID.randomUUID()
        val bytes = "document fixture $id".toByteArray()
        val doc = StoredDocument(id, app.id, app.companyId, owner.id, "report.pdf", "application/pdf",
            bytes.size.toLong(), "0".repeat(64), "${app.id}/$id.pdf", DocumentStatus.UNRECOGNIZED,
            null, null, null, null, null, emptyMap(), null, null, OffsetDateTime.now())
        storage.put(doc.storageKey, bytes)
        documents.insert(doc)
        val saved = documents.findById(id)!!
        val history = events.listByApplication(app.id)
        val failure = IllegalStateException("Не удалось записать событие удаления")

        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
            assertThat(documents.findById(id)).isNull()
            invocation.callRealMethod()
            assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
            throw failure
        }.`when`(events).append(app, EventTypes.DOCUMENT_REMOVED, ActorType.CLIENT, user.id, user.name,
            payload = mapOf("documentId" to id, "fileName" to doc.fileName))

        assertThatThrownBy { deletion.delete(user, app.id, id) }.isSameAs(failure)
        assertThat(documents.findById(id)).isEqualTo(saved)
        assertThat(events.listByApplication(app.id)).isEqualTo(history)
        assertThat(storage.get(doc.storageKey)).isEqualTo(bytes)

        reset(events)
        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
            assertThat(documents.findById(id)).isNull()
            assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
            invocation.callRealMethod()
        }.`when`(storage).delete(doc.storageKey)
        deletion.delete(user, app.id, id)
        assertThat(documents.findById(id)).isNull()
        assertThat(events.listByApplication(app.id).last().type).isEqualTo(EventTypes.DOCUMENT_REMOVED)
        assertThatThrownBy { storage.get(doc.storageKey) }.isInstanceOf(java.nio.file.NoSuchFileException::class.java)
    }
}
