package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentEvidence
import ru.smartcredit.api.document.DocumentEvidencePolicy
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStatus
import ru.smartcredit.api.document.DocumentStorage
import ru.smartcredit.api.document.DocumentView
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

import ru.smartcredit.api.document.*
import java.time.LocalDate
@Service
internal class DocumentViewProjector(private val evidencePolicy: DocumentEvidencePolicy) {
    fun project(docs: List<StoredDocument>, c: DocumentViewContext): List<DocumentView> {
        return docs.map { d ->
            val revenue = evidencePolicy.revenue(d)
            val annual = evidencePolicy.annualize(d, c.registeredAt)
            DocumentView(
                id = d.id, fileName = d.fileName, contentType = d.contentType, sizeBytes = d.sizeBytes, uploadedAt = d.createdAt,
                status = d.status, statusTitle = STATUS_TITLES.getValue(d.status), method = d.method?.title,
                kind = d.kind, kindTitle = d.kind?.title, inn = d.docInn, year = d.docYear, revenue = revenue,
                revenueLine = d.kind?.let(DocumentEvidencePolicy::revenueLine), netProfit = d.lines[IncomeStatementLines.NET_PROFIT],
                annualizedRevenue = annual?.takeIf { it.activeDays != null }?.amount,
                usedAsEvidence = c.evidenceId == d.id,
                checks = evidencePolicy.checks(d, c.inn, c.registeredAt, c.year, c.declared, c.girbo),
                recognitionMs = d.recognitionMs, canDelete = c.canDelete,
            )
        }
    }
    companion object {
        private val STATUS_TITLES = mapOf(
            DocumentStatus.RECOGNIZED to "Распознан",
            DocumentStatus.UNRECOGNIZED to "Не распознан",
            DocumentStatus.FAILED to "Не удалось прочитать",
        )
    }
}
