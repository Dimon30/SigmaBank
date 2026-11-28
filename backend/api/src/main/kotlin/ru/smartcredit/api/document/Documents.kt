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
)

@Repository
class DocumentRepository(private val jdbc: JdbcClient, private val json: Jsonb) {

    fun insert(d: StoredDocument) {
        jdbc.sql(
            """
            insert into documents (id, application_id, company_id, uploaded_by, file_name, content_type, size_bytes, sha256,
                storage_key, status, method, kind, doc_inn, doc_year, unit, lines, recognition_ms, error, created_at)
            values (:id, :app, :company, :by, :name, :type, :size, :sha, :key, :status, :method, :kind, :inn, :year, :unit,
                cast(:lines as jsonb), :ms, :error, :createdAt)
            """,
        )
            .param("id", d.id).param("app", d.applicationId).param("company", d.companyId).param("by", d.uploadedBy)
            .param("name", d.fileName).param("type", d.contentType).param("size", d.sizeBytes).param("sha", d.sha256)
            .param("key", d.storageKey).param("status", d.status.name).param("method", d.method?.name)
            .param("kind", d.kind?.name).param("inn", d.docInn).param("year", d.docYear).param("unit", d.unit?.name)
            .param("lines", json.write(d.lines)).param("ms", d.recognitionMs).param("error", d.error)
            .param("createdAt", d.createdAt)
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
        jdbc.sql("select file_name from documents where application_id = :app and created_at >= :since order by created_at")
            .param("app", applicationId).param("since", since)
            .query { rs, _ -> requireNotNull(rs.getString("file_name")) }.list()

    fun delete(id: UUID) {
        jdbc.sql("delete from documents where id = :id").param("id", id).update()
    }

    private fun map(rs: ResultSet, @Suppress("UNUSED_PARAMETER") n: Int) = StoredDocument(
        id = rs.getObject("id", UUID::class.java),
        applicationId = rs.getObject("application_id", UUID::class.java),
        companyId = rs.getObject("company_id", UUID::class.java),
        uploadedBy = rs.getObject("uploaded_by", UUID::class.java),
        fileName = rs.getString("file_name"),
        contentType = rs.getString("content_type"),
        sizeBytes = rs.getLong("size_bytes"),
        sha256 = rs.getString("sha256"),
        storageKey = rs.getString("storage_key"),
        status = DocumentStatus.valueOf(rs.getString("status")),
        method = rs.getString("method")?.let(RecognitionMethod::valueOf),
        kind = rs.getString("kind")?.let(ReportKind::valueOf),
        docInn = rs.getString("doc_inn"),
        docYear = rs.getObject("doc_year") as Int?,
        unit = rs.getString("unit")?.let(ReportUnit::valueOf),
        lines = json.tree(rs.getString("lines")).properties().associate { (k, v) -> k to v.decimalValue() },
        recognitionMs = rs.getObject("recognition_ms") as Int?,
        error = rs.getString("error"),
        createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
    )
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

    override fun put(key: String, bytes: ByteArray) {
        val path = resolve(key)
        Files.createDirectories(path.parent)
        Files.write(path, bytes)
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
}
