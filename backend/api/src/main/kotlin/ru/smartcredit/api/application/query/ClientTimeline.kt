package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes.DRAFT_CREATED
import ru.smartcredit.api.application.EventTypes.SUBMITTED
import ru.smartcredit.api.application.EventTypes.CANCELLED
import ru.smartcredit.api.application.EventTypes.STATUS_CHANGED
import ru.smartcredit.api.application.EventTypes.SOURCES_COLLECTED
import ru.smartcredit.api.application.EventTypes.SOURCE_RETRY
import ru.smartcredit.api.application.EventTypes.INFO_PROVIDED
import ru.smartcredit.api.application.EventTypes.OFFER_ACCEPTED
import ru.smartcredit.api.application.EventTypes.OFFER_DECLINED
import ru.smartcredit.api.application.EventTypes.CONTRACT_SIGNED
import ru.smartcredit.api.application.EventTypes.ASSIGNED
import ru.smartcredit.api.application.EventTypes.DOCUMENT_UPLOADED
import ru.smartcredit.api.application.EventTypes.DOCUMENT_REMOVED
import tools.jackson.databind.JsonNode

/** Клиентские названия событий и пояснения к истории документов. */
object ClientTimeline {
    private val STATUS_TITLES = mapOf(
        ApplicationStatus.CHECKING to "Проверяем данные заявки",
        ApplicationStatus.ENRICHMENT to "Запрашиваем сведения из реестров и бюро кредитных историй",
        ApplicationStatus.SCORING to "Оцениваем заявку",
        ApplicationStatus.MANUAL_REVIEW to "Заявку рассматривает специалист",
        ApplicationStatus.INFO_REQUESTED to "Банку нужны данные",
        ApplicationStatus.APPROVED to "Решение: кредит одобрен",
        ApplicationStatus.COUNTER_OFFER to "Решение: банк предлагает другие условия",
        ApplicationStatus.REJECTED to "Решение: отказ",
        ApplicationStatus.SIGNED to "Договор подписан",
        ApplicationStatus.ISSUED to "Кредит выдан",
    )

    private val MAPPER = tools.jackson.databind.json.JsonMapper.builder().build()

    private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен")

    fun clientTimelineItem(e: ApplicationEvent): TimelineItem? {
        val payload = runCatching { MAPPER.readTree(e.payload) }.getOrNull()
        fun text(field: String) = payload?.get(field)?.takeIf { it.isString }?.asString()
        val (title, description) = when (e.type) {
            DRAFT_CREATED -> "Черновик заявки создан" to null
            SUBMITTED -> "Заявка отправлена в банк" to "Начинаем проверку данных"
            CANCELLED -> "Заявка отозвана" to null
            STATUS_CHANGED -> (STATUS_TITLES[e.toStatus] ?: return null) to text("message")
            SOURCES_COLLECTED -> "Сведения получены" to payload?.get("sources")?.joinToString(", ") {
                "${it.get("title").asString()} — ${SOURCE_STATUS[it.get("status").asString()] ?: it.get("status").asString()}"
            }
            SOURCE_RETRY -> "Источник отвечает с задержкой — повторяем запрос" to payload?.let {
                "${it.get("sources").joinToString { s -> s.asString() }}: повтор через ${it.get("nextInSeconds").asInt()} с " +
                    "(попытка ${it.get("attempt").asInt()} из ${it.get("maxAttempts").asInt()})"
            }
            INFO_PROVIDED -> "Вы ответили на запрос банка" to "Заявка снова на проверке"
            OFFER_ACCEPTED -> "Вы приняли предложение" to "Осталось подписать договор"
            OFFER_DECLINED -> "Вы отказались от предложения" to null
            CONTRACT_SIGNED -> "Вы подписали договор ${text("contractNumber").orEmpty()}" to "Простая электронная подпись, идентификатор ${text("signatureId").orEmpty()}"
            ASSIGNED -> "Заявку взял в работу специалист банка" to null
            DOCUMENT_UPLOADED -> "Вы приложили документ ${text("fileName").orEmpty()}" to documentNote(payload)
            DOCUMENT_REMOVED -> "Вы удалили документ ${text("fileName").orEmpty()}" to null
            else -> return null
        }
        val actor = when (e.actorType) {
            ActorType.CLIENT -> "Вы"
            ActorType.EMPLOYEE -> "Специалист банка"
            ActorType.SYSTEM -> "Кредитный конвейер"
        }
        return TimelineItem(e.id, e.type, title, description, e.createdAt, actor)
    }

    /** «Декларация по УСН за 2025 г. — распознан» по полезной нагрузке события загрузки. */
    fun documentNote(payload: JsonNode?): String? {
        val kind = payload?.get("kindTitle")?.takeIf { it.isString }?.asString()
        val year = payload?.get("year")?.takeIf { it.isNumber }?.asInt()
        val status = when (payload?.get("status")?.takeIf { it.isString }?.asString()) {
            "RECOGNIZED" -> "распознан"
            "UNRECOGNIZED" -> "показатели не найдены"
            "FAILED" -> "файл не удалось прочитать"
            else -> null
        }
        return listOfNotNull(kind?.let { k -> year?.let { "$k за $it г." } ?: k }, status).joinToString(" — ").ifEmpty { null }
    }
}
