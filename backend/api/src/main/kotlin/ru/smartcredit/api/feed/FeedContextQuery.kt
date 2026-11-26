package ru.smartcredit.api.feed

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.company.Company
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved

/** Профиль персонализации: частичный снимок заявки имеет приоритет перед общими сведениями. */
@Service
internal class FeedContextQuery(private val sources: AssessmentSourceQueryService, private val insights: CompanyInsights) {
    fun read(company: Company, apps: List<Application>): FeedContext {
        val latest = apps.firstOrNull { it.status != ApplicationStatus.DRAFT }
        val sourceData = latest?.let { sources.read(it.id) }
        val fromApps = sourceData?.taxpayer to sourceData?.turnover
        val (taxpayer, turnover) = if (fromApps.first != null || fromApps.second != null) fromApps else insights.of(company.inn)
        val section = company.okvedMain?.let(Okved::sectionOf)
        val stages = if (apps.isEmpty()) setOf("NONE") else apps.map { stageOf(it.status) }.toSet()
        val labels = buildList {
            add(if (company.kind == EntityKind.IP) "ИП" else "Юрлицо")
            section?.let { s -> add(Okved.SECTIONS[s]?.let { "Отрасль: ${it.lowercase()}" } ?: "Раздел ОКВЭД $s") }
            taxpayer?.smbCategory?.let { add(FeedSegments.SMB_TITLES[it] ?: it) }
            if (turnover?.isClient == true) add("Клиент банка")
        }
        return FeedContext(company.kind, section, taxpayer?.smbCategory, turnover?.isClient, turnover?.averageMonthlyCredit,
            stages, labels, company.okvedMain)
    }

    private fun stageOf(status: ApplicationStatus): String = when (status) {
        ApplicationStatus.DRAFT -> "DRAFT"
        ApplicationStatus.SUBMITTED, ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING,
        ApplicationStatus.MANUAL_REVIEW -> "IN_REVIEW"
        ApplicationStatus.INFO_REQUESTED -> "INFO_REQUESTED"
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER -> "DECISION"
        ApplicationStatus.OFFER_ACCEPTED, ApplicationStatus.SIGNED -> "SIGNING"
        ApplicationStatus.ISSUED -> "ISSUED"
        ApplicationStatus.REJECTED -> "REJECTED"
        ApplicationStatus.DECLINED, ApplicationStatus.CANCELLED -> "CLOSED"
    }

}
