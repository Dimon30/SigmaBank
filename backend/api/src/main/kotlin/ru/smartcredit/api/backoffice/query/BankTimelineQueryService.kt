package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ClientTimeline
import ru.smartcredit.api.backoffice.BankTimelineItem
import ru.smartcredit.api.common.Jsonb
import java.util.UUID

/** История для сотрудника банка: подписи событий и пояснения по сохранённым данным. */
@Service
class BankTimelineQueryService(private val events: EventRepository, private val json: Jsonb) {
    fun list(id: UUID): List<BankTimelineItem> = events.listByApplication(id).map(::bankTimelineItem)

    private fun bankTimelineItem(e: ApplicationEvent): BankTimelineItem {
        val payload = json.tree(e.payload)
        val title = fixedTitles[e.type] ?: EventTypes.salesTitles[e.type] ?: dynamicTitle(e, payload)
        val description = description(e, payload)
        val actor = when (e.actorType) {
            ActorType.CLIENT -> "Клиент"
            ActorType.EMPLOYEE -> e.actorName ?: "Сотрудник"
            ActorType.SALES_AGENT -> e.actorName ?: "Агент продаж"
            ActorType.SYSTEM -> "Конвейер"
        }
        return BankTimelineItem(e.id, e.type, title, description, e.createdAt, actor)
    }

    private fun text(payload: tools.jackson.databind.JsonNode, field: String): String? =
        payload.get(field)?.takeIf { it.isString }?.asString()

    private fun dynamicTitle(e: ApplicationEvent, payload: tools.jackson.databind.JsonNode): String {
        fun text(field: String) = text(payload, field)
        return when (e.type) {
            EventTypes.SCORING_COMPLETED -> "Скоринг: ${payload.get("score")?.asInt()} баллов, грейд ${text("grade")}"
            EventTypes.CONTRACT_SIGNED -> "Договор ${text("contractNumber").orEmpty()} подписан ПЭП"
            EventTypes.ASSIGNED -> "Заявку взял(а) в работу: ${text("assignee").orEmpty()}"
            EventTypes.DOCUMENT_UPLOADED -> "Клиент приложил документ ${text("fileName").orEmpty()}"
            EventTypes.DOCUMENT_REMOVED -> "Клиент удалил документ ${text("fileName").orEmpty()}"
            EventTypes.STATUS_CHANGED -> "${e.fromStatus?.title ?: "—"} → ${e.toStatus?.title ?: "—"}"
            else -> e.type
        }
    }

    private fun description(e: ApplicationEvent, payload: tools.jackson.databind.JsonNode): String? {
        fun text(field: String) = text(payload, field)
        return when (e.type) {
            EventTypes.SOURCES_COLLECTED -> payload.get("sources")?.joinToString(", ") {
                "${it.get("title").asString()}: ${SOURCE_STATUS[it.get("status").asString()]}"
            }
            EventTypes.SOURCE_RETRY -> "${payload.get("sources")?.joinToString { it.asString() }} — попытка ${payload.get("attempt")?.asInt()} из ${payload.get("maxAttempts")?.asInt()}"
            EventTypes.DOCUMENT_UPLOADED -> ClientTimeline.documentNote(payload)
            else -> text("message")
        }
    }

    private val fixedTitles = mapOf(
        EventTypes.DRAFT_CREATED to "Клиент создал черновик",
        EventTypes.SUBMITTED to "Клиент отправил заявку",
        EventTypes.CANCELLED to "Клиент отозвал заявку",
        EventTypes.SOURCES_COLLECTED to "Получены ответы источников",
        EventTypes.SOURCE_RETRY to "Источник не ответил — повтор",
        EventTypes.INFO_PROVIDED to "Клиент ответил на запрос",
        EventTypes.OFFER_ACCEPTED to "Клиент принял предложение",
        EventTypes.OFFER_DECLINED to "Клиент отказался от предложения",
    )


    companion object {
        private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен")
    }
}
