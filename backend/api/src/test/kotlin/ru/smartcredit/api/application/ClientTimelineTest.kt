package ru.smartcredit.api.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import ru.smartcredit.api.application.query.ClientTimeline
import tools.jackson.databind.json.JsonMapper
import java.time.OffsetDateTime
import java.util.UUID

class ClientTimelineTest {
    private val mapper = JsonMapper.builder().build()

    @ParameterizedTest
    @CsvSource(
        "DRAFT_CREATED,Черновик заявки создан", "SUBMITTED,Заявка отправлена в банк", "CANCELLED,Заявка отозвана",
        "INFO_PROVIDED,Вы ответили на запрос банка", "OFFER_ACCEPTED,Вы приняли предложение",
        "OFFER_DECLINED,Вы отказались от предложения", "ASSIGNED,Заявку взял в работу специалист банка",
    )
    fun `основные действия сохраняют понятные клиентские названия`(type: String, title: String) {
        val item = ClientTimeline.clientTimelineItem(event(type, "not JSON"))!!
        assertThat(item.title).isEqualTo(title)
        assertThat(item.id).isEqualTo(7)
        assertThat(item.type).isEqualTo(type)
    }

    @ParameterizedTest
    @CsvSource("CLIENT,Вы", "EMPLOYEE,Специалист банка", "SYSTEM,Кредитный конвейер")
    fun `клиент видит роль автора вместо внутренних персональных данных`(actor: ActorType, title: String) {
        assertThat(ClientTimeline.clientTimelineItem(event("SUBMITTED").copy(actorType = actor))!!.actor).isEqualTo(title)
    }

    @Test
    fun `внутренний скоринг неизвестные события и скрытые статусы не попадают в клиентскую историю`() {
        assertThat(ClientTimeline.clientTimelineItem(event("SCORING_COMPLETED"))).isNull()
        assertThat(ClientTimeline.clientTimelineItem(event("UNKNOWN"))).isNull()
        assertThat(ClientTimeline.clientTimelineItem(event("STATUS_CHANGED").copy(toStatus = ApplicationStatus.DRAFT))).isNull()
        val status = ClientTimeline.clientTimelineItem(event("STATUS_CHANGED", """{"message":"Проверка"}""")
            .copy(toStatus = ApplicationStatus.CHECKING))!!
        assertThat(status.title).isEqualTo("Проверяем данные заявки")
        assertThat(status.description).isEqualTo("Проверка")
    }

    @Test
    fun `ответы и повторы источников описываются с сохранением неизвестного статуса`() {
        val collected = ClientTimeline.clientTimelineItem(event("SOURCES_COLLECTED", """
            {"sources":[{"title":"БКИ","status":"OK"},{"title":"Другой","status":"NEW"}]}
        """))!!
        assertThat(collected.description).isEqualTo("БКИ — получены, Другой — NEW")
        val retry = ClientTimeline.clientTimelineItem(event("SOURCE_RETRY", """
            {"sources":["БКИ"],"nextInSeconds":3,"attempt":2,"maxAttempts":4}
        """))!!
        assertThat(retry.description).isEqualTo("БКИ: повтор через 3 с (попытка 2 из 4)")
    }

    @Test
    fun `договор и документы показывают только текстовые реквизиты и пояснения распознавания`() {
        val signed = ClientTimeline.clientTimelineItem(event("CONTRACT_SIGNED", """{"contractNumber":"КД-1","signatureId":"ПЭП-1"}"""))!!
        assertThat(signed.title).isEqualTo("Вы подписали договор КД-1")
        assertThat(signed.description).isEqualTo("Простая электронная подпись, идентификатор ПЭП-1")
        val uploaded = ClientTimeline.clientTimelineItem(event("DOCUMENT_UPLOADED", """
            {"fileName":"УСН.pdf","kindTitle":"Декларация","year":2025,"status":"RECOGNIZED"}
        """))!!
        assertThat(uploaded.title).isEqualTo("Вы приложили документ УСН.pdf")
        assertThat(uploaded.description).isEqualTo("Декларация за 2025 г. — распознан")
        assertThat(ClientTimeline.clientTimelineItem(event("DOCUMENT_REMOVED", """{"fileName":"УСН.pdf"}"""))!!.title)
            .isEqualTo("Вы удалили документ УСН.pdf")
        assertThat(ClientTimeline.clientTimelineItem(event("DOCUMENT_REMOVED", """{"fileName":42}"""))!!.title)
            .isEqualTo("Вы удалили документ ")
        assertThat(ClientTimeline.documentNote(null)).isNull()
        assertThat(ClientTimeline.documentNote(mapper.readTree("{}"))).isNull()
        assertThat(ClientTimeline.documentNote(mapper.readTree("""{"kindTitle":"Декларация","status":"UNRECOGNIZED"}""")))
            .isEqualTo("Декларация — показатели не найдены")
        assertThat(ClientTimeline.documentNote(mapper.readTree("""{"kindTitle":7,"year":"2025","status":"FAILED"}""")))
            .isEqualTo("файл не удалось прочитать")
    }

    private fun event(type: String, payload: String = "{}") = ApplicationEvent(7, UUID.randomUUID(), UUID.randomUUID(),
        type, null, null, ActorType.SYSTEM, null, "Внутреннее имя", payload, OffsetDateTime.parse("2026-11-26T00:00:00Z"))
}
