package ru.smartcredit.api.document

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportUnit
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

enum class DocumentStatus { UPLOADED, PROCESSING, RECOGNIZED, UNRECOGNIZED, FAILED }

enum class RecognitionMethod(val title: String) {
    PDF_TEXT("текстовый слой PDF"),
    OCR("распознавание изображения (OCR)"),
}

data class StoredDocument(
    val id: UUID,
    val applicationId: UUID,
    val companyId: UUID,
    val uploadedBy: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String,
    val storageKey: String,
    val status: DocumentStatus,
    val method: RecognitionMethod?,
    val kind: ReportKind?,
    val docInn: String?,
    val docYear: Int?,
    val unit: ReportUnit?,
    /** Код строки → значение в рублях. */
    val lines: Map<String, BigDecimal>,
    val recognitionMs: Int?,
    val error: String?,
    val createdAt: OffsetDateTime,
    val wrappedFileKey: ByteArray? = null,
    val encryptedMetadata: ByteArray? = null,
)

@Repository
class DocumentRepository(private val jdbc: JdbcClient, private val json: Jsonb, private val vault: DocumentVault) {

    fun insert(d: StoredDocument) {
        jdbc.sql(
            """
            insert into documents (id, application_id, company_id, uploaded_by, file_name, content_type, size_bytes, sha256,
                storage_key, status, method, kind, doc_inn, doc_year, unit, lines, recognition_ms, error, created_at,
                wrapped_file_key, encrypted_metadata)
            values (:id, :app, :company, :by, :name, :type, :size, :sha, :key, :status, :method, :kind, :inn, :year, :unit,
                cast(:lines as jsonb), :ms, :error, :createdAt, :wrappedKey, :encryptedMetadata)
            """,
        )
            .param("id", d.id).param("app", d.applicationId).param("company", d.companyId).param("by", d.uploadedBy)
            .param("name", if (d.encryptedMetadata == null) d.fileName else ENCRYPTED_PLACEHOLDER)
            .param("type", d.contentType).param("size", d.sizeBytes)
            .param("sha", if (d.encryptedMetadata == null) d.sha256 else ENCRYPTED_PLACEHOLDER)
            .param("key", d.storageKey).param("status", d.status.name)
            .param("method", if (d.encryptedMetadata == null) d.method?.name else null)
            .param("kind", if (d.encryptedMetadata == null) d.kind?.name else null)
            .param("inn", if (d.encryptedMetadata == null) d.docInn else null)
            .param("year", if (d.encryptedMetadata == null) d.docYear else null)
            .param("unit", if (d.encryptedMetadata == null) d.unit?.name else null)
            .param("lines", json.write(if (d.encryptedMetadata == null) d.lines else emptyMap<String, BigDecimal>()))
            .param("ms", if (d.encryptedMetadata == null) d.recognitionMs else null)
            .param("error", if (d.encryptedMetadata == null) d.error else null)
            .param("createdAt", d.createdAt).param("wrappedKey", d.wrappedFileKey)
            .param("encryptedMetadata", d.encryptedMetadata)
            .update()
    }

    fun findById(id: UUID): StoredDocument? =
        jdbc.sql("select * from documents where id = :id").param("id", id).query(::map).optional().orElse(null)

    fun listByApplication(applicationId: UUID): List<StoredDocument> =
        jdbc.sql("select * from documents where application_id = :app order by created_at").param("app", applicationId).query(::map).list()

    fun countSince(applicationId: UUID, since: OffsetDateTime): Long =
        jdbc.sql("select count(*) from documents where application_id = :app and created_at >= :since")
            .param("app", applicationId).param("since", since).query(Long::class.java).single()

    fun fileNamesSince(applicationId: UUID, since: OffsetDateTime): List<String> =
        listByApplication(applicationId).filter { !it.createdAt.isBefore(since) }.map { it.fileName }

    fun delete(id: UUID) {
        jdbc.sql("delete from documents where id = :id").param("id", id).update()
    }

    fun updateRecognition(document: StoredDocument, outcome: RecognitionOutcome): Int {
        val updated = document.copy(
            status = outcome.status, method = outcome.method, kind = outcome.parsed?.kind,
            docInn = outcome.parsed?.inn, docYear = outcome.parsed?.year, unit = outcome.parsed?.unit,
            lines = outcome.parsed?.lines.orEmpty(), recognitionMs = outcome.millis, error = outcome.error,
        )
        val wrappedKey = document.wrappedFileKey
        val encryptedMetadata = if (wrappedKey != null) vault.encryptMetadata(metadata(updated), wrappedKey) else null
        return jdbc.sql("""update documents set status=:status, method=:method, kind=:kind, doc_inn=:inn, doc_year=:year,
            unit=:unit, lines=cast(:lines as jsonb), recognition_ms=:ms, error=:error, encrypted_metadata=:metadata
            where id=:id""")
            .param("id", updated.id).param("status", updated.status.name)
            .param("method", if (encryptedMetadata == null) updated.method?.name else null)
            .param("kind", if (encryptedMetadata == null) updated.kind?.name else null)
            .param("inn", if (encryptedMetadata == null) updated.docInn else null)
            .param("year", if (encryptedMetadata == null) updated.docYear else null)
            .param("unit", if (encryptedMetadata == null) updated.unit?.name else null)
            .param("lines", json.write(if (encryptedMetadata == null) updated.lines else emptyMap<String, BigDecimal>()))
            .param("ms", if (encryptedMetadata == null) updated.recognitionMs else null)
            .param("error", if (encryptedMetadata == null) updated.error else null)
            .param("metadata", encryptedMetadata).update()
    }

    fun markRecognitionFailed(id: UUID, message: String): Int {
        val document = findById(id) ?: return 0
        return updateRecognition(document, RecognitionOutcome(DocumentStatus.FAILED, null, null, null, message))
    }

    private fun metadata(document: StoredDocument): ByteArray = json.write(mapOf(
        "fileName" to document.fileName, "sha256" to document.sha256, "method" to document.method?.name,
        "kind" to document.kind?.name, "docInn" to document.docInn, "docYear" to document.docYear,
        "unit" to document.unit?.name, "lines" to document.lines, "recognitionMs" to document.recognitionMs,
        "error" to document.error,
    )).encodeToByteArray()

    private fun map(rs: ResultSet, @Suppress("UNUSED_PARAMETER") n: Int): StoredDocument {
        val wrappedKey = rs.getBytes("wrapped_file_key")
        val encryptedMetadata = rs.getBytes("encrypted_metadata")
        val metadata = if (wrappedKey != null && encryptedMetadata != null) {
            json.tree(vault.openMetadata(encryptedMetadata, wrappedKey).decodeToString())
        } else null
        fun metaString(name: String, legacy: String?) = metadata?.path(name)?.takeUnless { it.isNull }?.asText() ?: legacy
        fun metaInt(name: String, legacy: Int?) = metadata?.path(name)?.takeUnless { it.isNull }?.asInt() ?: legacy
        val method = metaString("method", rs.getString("method"))?.let(RecognitionMethod::valueOf)
        val kind = metaString("kind", rs.getString("kind"))?.let(ReportKind::valueOf)
        val unit = metaString("unit", rs.getString("unit"))?.let(ReportUnit::valueOf)
        val lines = if (metadata == null) json.tree(rs.getString("lines")).properties().associate { (k, v) -> k to v.decimalValue() }
        else metadata.path("lines").properties().associate { (k, v) -> k to v.decimalValue() }
        return StoredDocument(
        id = rs.getObject("id", UUID::class.java),
        applicationId = rs.getObject("application_id", UUID::class.java),
        companyId = rs.getObject("company_id", UUID::class.java),
        uploadedBy = rs.getObject("uploaded_by", UUID::class.java),
        fileName = metaString("fileName", rs.getString("file_name")) ?: ENCRYPTED_PLACEHOLDER,
        contentType = rs.getString("content_type"),
        sizeBytes = rs.getLong("size_bytes"),
        sha256 = metaString("sha256", rs.getString("sha256")) ?: ENCRYPTED_PLACEHOLDER,
        storageKey = rs.getString("storage_key"),
        status = DocumentStatus.valueOf(rs.getString("status")),
        method = method,
        kind = kind,
        docInn = metaString("docInn", rs.getString("doc_inn")),
        docYear = metaInt("docYear", rs.getObject("doc_year") as Int?),
        unit = unit,
        lines = lines,
        recognitionMs = metaInt("recognitionMs", rs.getObject("recognition_ms") as Int?),
        error = metaString("error", rs.getString("error")),
        createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
        wrappedFileKey = wrappedKey,
        encryptedMetadata = encryptedMetadata,
        )
    }

    companion object { private const val ENCRYPTED_PLACEHOLDER = "[encrypted]" }
}

/** Хранилище файлов. Сейчас — каталог на volume; интерфейс позволяет заменить его на S3-совместимое хранилище. */
interface DocumentStorage {
    fun put(key: String, bytes: ByteArray)
    fun get(key: String): ByteArray
    fun delete(key: String)
}

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name=["app.documents.storage"], havingValue="filesystem", matchIfMissing=true)
class FileSystemDocumentStorage(props: AppProperties) : DocumentStorage {
    private val root: Path = Path.of(props.documents.dir).toAbsolutePath().normalize()

    init {
        Files.createDirectories(root)
        restrictDirectory(root)
    }

    override fun put(key: String, bytes: ByteArray) {
        val path = resolve(key)
        Files.createDirectories(path.parent)
        restrictDirectory(path.parent)
        Files.write(path, bytes)
        runCatching { Files.setPosixFilePermissions(path, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)) }
    }

    override fun get(key: String): ByteArray = Files.readAllBytes(resolve(key))

    override fun delete(key: String) {
        Files.deleteIfExists(resolve(key))
    }

    /** Ключ строится сервером из UUID, но путь всё равно проверяем: выйти за пределы каталога нельзя. */
    private fun resolve(key: String): Path {
        val path = root.resolve(key).normalize()
        require(path.startsWith(root)) { "Недопустимый ключ хранилища" }
        return path
    }

    private fun restrictDirectory(path: Path) = runCatching {
        Files.setPosixFilePermissions(path, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE))
    }
}
