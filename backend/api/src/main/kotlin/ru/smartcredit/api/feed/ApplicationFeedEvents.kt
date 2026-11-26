package ru.smartcredit.api.feed

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ClientTimeline
import ru.smartcredit.api.assessment.CreditPolicy
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime

private val PIPELINE_STEPS = setOf(ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING)

@Service
internal class ApplicationFeedEvents(private val events: EventRepository) {
    /** В ленту попадают вехи заявки; промежуточные шаги конвейера остаются в истории заявки. */
    private fun ApplicationEvent.isMilestone(): Boolean = when (type) {
        EventTypes.DRAFT_CREATED, EventTypes.SOURCES_COLLECTED, EventTypes.SOURCE_RETRY, EventTypes.SCORING_COMPLETED,
        EventTypes.DOCUMENT_UPLOADED, EventTypes.DOCUMENT_REMOVED -> false
        EventTypes.STATUS_CHANGED -> toStatus !in PIPELINE_STEPS
        else -> true
    }

    fun recentEvents(apps: List<Application>): List<FeedCard> {
        val numbers = apps.associate { it.id to it.number }
        return apps.flatMap { events.listByApplication(it.id) }
            .filter { it.isMilestone() }
            .mapNotNull { e -> ClientTimeline.clientTimelineItem(e)?.let { e to it } }
            .sortedByDescending { it.first.id }
            .take(5)
            .map { (e, item) ->
                FeedCard("event:${e.id}", FeedKind.EVENT, item.title, listOfNotNull("Заявка ${numbers[e.applicationId]}", item.description).joinToString(" · "),
                    "/applications/${e.applicationId}", "Открыть заявку", e.createdAt, pinned = false, read = false,
                    why = listOf("Событие по вашей заявке"))
            }
    }

}
