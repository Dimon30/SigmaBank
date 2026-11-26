package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.fns.EntityKind
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

import java.util.UUID
internal data class EnrichmentPlan(val companyId: UUID, val inn: String, val isOrganization: Boolean, val consent: LocalDate)
@Component
internal class EnrichmentPlanQuery(private val companies: CompanyRepository) {
    fun read(app: Application): EnrichmentPlan {
        val company = companies.findById(app.companyId)!!
        return EnrichmentPlan(company.id, company.inn, company.kind == EntityKind.UL, consentDate(app.bkiConsentAt))
    }
    private fun consentDate(at: OffsetDateTime?): LocalDate =
        at?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()

}
@Component
internal class RegistryEnrichment(private val companies: CompanyRepository, private val registry: RegistryClient) {
    fun read(companyId: UUID, inn: String): SourceResult<Any> {
            try {
                val extract = registry.extract(inn)
                companies.applyRegistry(companyId, extract)
                return SourceResult.Ok(mapOf("status" to extract.status, "okved" to extract.mainActivity?.code, "registeredAt" to extract.registeredAt))
            } catch (e: SourceUnavailableException) {
                return SourceResult.Unavailable(e.message ?: "ЕГРЮЛ недоступен")
            } catch (e: SourceDataException) {
                return SourceResult.Unavailable(e.message ?: "ЕГРЮЛ вернул данные не по формату")
            }
    }
}
@Component
internal class EnrichmentFetcher(private val sourceResults: SourceResultRepository, private val metrics: RuntimeMetrics) {
    fun fetch(applicationId: UUID, cached: Map<SourceCode, StoredSourceResult>, source: SourceCode, call: () -> SourceResult<Any>) {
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
                is SourceResult.Ok -> sourceResults.saveSource(applicationId, source, "OK", result.data, latency, null)
                is SourceResult.NotFound -> sourceResults.saveSource(applicationId, source, "NOT_FOUND", null, latency, result.message)
                is SourceResult.Unavailable -> sourceResults.saveSource(applicationId, source, "UNAVAILABLE", null, latency, result.message)
            }
        }

}
