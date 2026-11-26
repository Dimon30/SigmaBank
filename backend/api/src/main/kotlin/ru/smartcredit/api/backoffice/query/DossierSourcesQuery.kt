package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.backoffice.SourceView
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import java.util.UUID

data class DossierSources(
    val taxpayer: TaxpayerData?,
    val statements: StatementsData?,
    val creditReport: BkiReportData?,
    val turnover: TurnoverData?,
    val states: List<SourceView>,
)

/** Банковское представление одного снимка источников, без повторного чтения и сетевых запросов. */
@Service
class DossierSourcesQuery(private val sources: AssessmentSourceQueryService) {
    fun read(applicationId: UUID): DossierSources {
        val snapshot = sources.read(applicationId)
        return DossierSources(
            snapshot.taxpayer, snapshot.statements, snapshot.creditReport, snapshot.turnover,
            snapshot.states.map {
                SourceView(it.source, it.source.title, it.status, SOURCE_STATUS[it.status] ?: it.status,
                    it.latencyMs, it.error, it.createdAt)
            },
        )
    }

    companion object {
        private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен")
    }
}
