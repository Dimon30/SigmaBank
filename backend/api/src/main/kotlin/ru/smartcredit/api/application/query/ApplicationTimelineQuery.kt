package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.EventRepository
import java.util.UUID

@Component
class ApplicationTimelineQuery(private val events: EventRepository) {
    fun read(id: UUID): List<TimelineItem> = events.listByApplication(id).mapNotNull(ClientTimeline::clientTimelineItem)
}
