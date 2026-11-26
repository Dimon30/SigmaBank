package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode

@Component
class EnrichmentSources internal constructor(private val plans: EnrichmentPlanQuery, private val registry: RegistryEnrichment,
    private val sources: SourceClients, private val sourceResults: SourceResultRepository, private val fetcher: EnrichmentFetcher) {
    fun collect(app: Application): List<StoredSourceResult> {
        val plan = plans.read(app)
        val cached = sourceResults.sources(app.id).associateBy { it.source }
        fetcher.fetch(app.id, cached, SourceCode.EGRUL) { registry.read(plan.companyId, plan.inn) }

        fetcher.fetch(app.id, cached, SourceCode.PB) { sources.taxpayer(plan.inn) }
        if (plan.isOrganization) {
            fetcher.fetch(app.id, cached, SourceCode.GIRBO) { sources.statements(plan.inn) }
        } else if (cached[SourceCode.GIRBO] == null) {
            sourceResults.saveSource(app.id, SourceCode.GIRBO, "NOT_FOUND", null, 0, "ИП не сдают бухгалтерскую отчётность в ГИР БО")
        }
        fetcher.fetch(app.id, cached, SourceCode.BKI) { sources.creditReport(plan.inn, plan.consent) }
        fetcher.fetch(app.id, cached, SourceCode.ABS) { sources.turnover(plan.inn) }

        return sourceResults.sources(app.id)
    }

}
