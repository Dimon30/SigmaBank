package ru.smartcredit.api.feed

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.company.Company
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved

import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData

@Service
internal class FeedSourceContextQuery(private val sources: AssessmentSourceQueryService, private val insights: CompanyInsights) {
    fun read(company: Company, apps: List<Application>): Pair<TaxpayerData?, TurnoverData?> {
        val latest = apps.firstOrNull { it.status != ApplicationStatus.DRAFT }
        val sourceData = latest?.let { sources.read(it.id) }
        val fromApps = sourceData?.taxpayer to sourceData?.turnover
        return if (fromApps.first != null || fromApps.second != null) fromApps else insights.of(company.inn)
    }
}
