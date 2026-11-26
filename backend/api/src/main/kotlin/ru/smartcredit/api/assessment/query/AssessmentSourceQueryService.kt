package ru.smartcredit.api.assessment.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import java.time.OffsetDateTime
import java.util.UUID

/** Состояние источника для отображения; сохранённый JSON остаётся внутри модуля оценки. */
data class AssessmentSourceState(
    val source: SourceCode,
    val status: String,
    val latencyMs: Int?,
    val error: String?,
    val createdAt: OffsetDateTime,
)

/** Один снимок ответов. Разбираются только запрошенные успешные источники. */
class AssessmentSourceSnapshot internal constructor(records: List<StoredSourceResult>, private val json: Jsonb) {
    private val bySource = records.associateBy { it.source }
    val states: List<AssessmentSourceState> = records.map {
        AssessmentSourceState(it.source, it.status, it.latencyMs, it.error, it.createdAt)
    }

    val taxpayer: TaxpayerData? get() = successful(SourceCode.PB, TaxpayerData::class.java)
    val statements: StatementsData? get() = successful(SourceCode.GIRBO, StatementsData::class.java)
    val creditReport: BkiReportData? get() = successful(SourceCode.BKI, BkiReportData::class.java)
    val turnover: TurnoverData? get() = successful(SourceCode.ABS, TurnoverData::class.java)
    val bkiAvailable: Boolean get() = bySource[SourceCode.BKI]?.status in setOf("OK", "NOT_FOUND")

    private fun <T> successful(source: SourceCode, type: Class<T>): T? =
        bySource[source]?.takeIf { it.status == "OK" }?.payload?.let { json.read(it, type) }
}

/** Читает сохранённые ответы без сетевых вызовов, кэша и отдельной транзакции. */
@Service
class AssessmentSourceQueryService(private val sourceResults: SourceResultRepository, private val json: Jsonb) {
    fun read(applicationId: UUID): AssessmentSourceSnapshot = AssessmentSourceSnapshot(sourceResults.sources(applicationId), json)
}
