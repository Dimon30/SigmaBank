package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.fns.EntityKind
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Получение и сохранение внешних сведений вне транзакции перехода; успешные ответы повторно не запрашиваются. */
@Component
class EnrichmentSources(
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
    private val sources: SourceClients,
    private val sourceResults: SourceResultRepository,
    private val metrics: RuntimeMetrics,
) {
    fun collect(app: Application): List<StoredSourceResult> {
        val company = companies.findById(app.companyId)!!
        val cached = sourceResults.sources(app.id).associateBy { it.source }
        val consent = consentDate(app.bkiConsentAt)

        fun fetch(source: SourceCode, call: () -> SourceResult<Any>) {
            if (cached[source]?.status in setOf("OK", "NOT_FOUND")) return
            val started = System.nanoTime()
            val result = call()
            val latency = (System.nanoTime() - started) / 1_000_000
            metrics.elapsed("integration.source", source.name, when (result) {
                is SourceResult.Ok -> "ok"
                is SourceResult.NotFound -> "not_found"
                is SourceResult.Unavailable -> "unavailable"
            }, started)
            when (result) {
                is SourceResult.Ok -> sourceResults.saveSource(app.id, source, "OK", result.data, latency, null)
                is SourceResult.NotFound -> sourceResults.saveSource(app.id, source, "NOT_FOUND", null, latency, result.message)
                is SourceResult.Unavailable -> sourceResults.saveSource(app.id, source, "UNAVAILABLE", null, latency, result.message)
            }
        }

        fetch(SourceCode.EGRUL) {
            try {
                val extract = registry.extract(company.inn)
                companies.applyRegistry(company.id, extract)
                SourceResult.Ok(mapOf("status" to extract.status, "okved" to extract.mainActivity?.code, "registeredAt" to extract.registeredAt))
            } catch (e: SourceUnavailableException) {
                SourceResult.Unavailable(e.message ?: "ЕГРЮЛ недоступен")
            } catch (e: SourceDataException) {
                SourceResult.Unavailable(e.message ?: "ЕГРЮЛ вернул данные не по формату")
            }
        }
        fetch(SourceCode.PB) { sources.taxpayer(company.inn) }
        if (company.kind == EntityKind.UL) {
            fetch(SourceCode.GIRBO) { sources.statements(company.inn) }
        } else if (cached[SourceCode.GIRBO] == null) {
            sourceResults.saveSource(app.id, SourceCode.GIRBO, "NOT_FOUND", null, 0, "ИП не сдают бухгалтерскую отчётность в ГИР БО")
        }
        fetch(SourceCode.BKI) { sources.creditReport(company.inn, consent) }
        fetch(SourceCode.ABS) { sources.turnover(company.inn) }

        return sourceResults.sources(app.id)
    }

    private fun consentDate(at: OffsetDateTime?): LocalDate =
        at?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()

}
