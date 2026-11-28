package ru.smartcredit.api.document

import jakarta.annotation.PostConstruct
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.common.Jsonb

/** Re-encrypts pre-V36 files before the application starts serving requests. */
@Component
@DependsOnDatabaseInitialization
class LegacyDocumentEncryption(
    private val jdbc: JdbcClient,
    private val storage: DocumentStorage,
    private val vault: DocumentVault,
    private val json: Jsonb,
    private val tasks: DocumentFileTasks,
    private val gate: DocumentMutationGate,
    transactions: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(transactions)

    @PostConstruct
    fun migrate() = gate.withMutation { migrateLocked() }

    private fun migrateLocked() {
        val createdObjects = mutableListOf<String>()
        try {
            transaction.executeWithoutResult {
                jdbc.sql("select pg_advisory_xact_lock(88331472)").query { _, _ -> Unit }.single()
                val legacy = jdbc.sql("select * from documents where wrapped_file_key is null for update")
                    .query { rs, _ -> LegacyDocument(
                        id = rs.getObject("id", java.util.UUID::class.java),
                        storageKey = rs.getString("storage_key"), fileName = rs.getString("file_name"),
                        sha256 = rs.getString("sha256"), method = rs.getString("method"), kind = rs.getString("kind"),
                        docInn = rs.getString("doc_inn"), docYear = rs.getObject("doc_year") as Int?,
                        unit = rs.getString("unit"), lines = json.tree(rs.getString("lines")),
                        recognitionMs = rs.getObject("recognition_ms") as Int?, error = rs.getString("error"),
                    ) }.list()
                legacy.forEach { doc ->
                    val payload = json.write(mapOf(
                        "fileName" to doc.fileName, "sha256" to doc.sha256, "method" to doc.method, "kind" to doc.kind,
                        "docInn" to doc.docInn, "docYear" to doc.docYear, "unit" to doc.unit, "lines" to doc.lines,
                        "recognitionMs" to doc.recognitionMs, "error" to doc.error,
                    )).encodeToByteArray()
                    val sealed = vault.seal(storage.get(doc.storageKey), payload)
                    val encryptedKey = "${doc.storageKey}.enc-v1"
                    storage.put(encryptedKey, sealed.file)
                    createdObjects += encryptedKey
                    jdbc.sql("""update documents set storage_key=:newKey, file_name='[encrypted]', sha256='[encrypted]',
                        method=null, kind=null, doc_inn=null, doc_year=null, unit=null, lines='{}'::jsonb,
                        recognition_ms=null, error=null, wrapped_file_key=:wrapped, encrypted_metadata=:metadata
                        where id=:id and wrapped_file_key is null""")
                        .param("newKey", encryptedKey).param("wrapped", sealed.wrappedKey)
                        .param("metadata", sealed.metadata).param("id", doc.id).update()
                    tasks.enqueueDeletion(doc.storageKey)
                }
            }
        } catch (error: Exception) {
            createdObjects.forEach { runCatching { storage.delete(it) } }
            throw IllegalStateException("Unable to encrypt legacy document files; startup stopped", error)
        }
    }

    private data class LegacyDocument(
        val id: java.util.UUID, val storageKey: String, val fileName: String, val sha256: String,
        val method: String?, val kind: String?, val docInn: String?, val docYear: Int?, val unit: String?,
        val lines: tools.jackson.databind.JsonNode, val recognitionMs: Int?, val error: String?,
    )
}
