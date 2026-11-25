package ru.smartcredit.api.document

import ru.smartcredit.fns.reports.ReportKind
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class DocumentView(
    val id: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val uploadedAt: OffsetDateTime,
    val status: DocumentStatus,
    val statusTitle: String,
    val method: String?,
    val kind: ReportKind?,
    val kindTitle: String?,
    val inn: String?,
    val year: Int?,
    /** Выручка (стр. 2110) или доходы за налоговый период (стр. 113), рубли — как в документе. */
    val revenue: BigDecimal?,
    val revenueLine: String?,
    val netProfit: BigDecimal?,
    /** Выручка в годовом выражении, если бизнес работал не весь отчётный год. */
    val annualizedRevenue: BigDecimal?,
    /** Документ принят как подтверждение выручки для оценки заявки. */
    val usedAsEvidence: Boolean,
    val checks: List<DocumentCheck>,
    val recognitionMs: Int?,
    val canDelete: Boolean,
)

class DocumentFile(val fileName: String, val contentType: String, val bytes: ByteArray)

data class DemoDocument(val form: String, val title: String, val year: Int, val formats: List<String>)

