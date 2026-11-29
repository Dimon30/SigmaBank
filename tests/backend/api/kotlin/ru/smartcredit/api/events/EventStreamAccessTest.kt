package ru.smartcredit.api.events

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ClientApplicationVisibility
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.Jsonb
import java.util.UUID
import java.time.OffsetDateTime

class EventStreamAccessTest {
    private val events = mockk<EventRepository>()
    private val json = mockk<Jsonb>()
    private val visibility = mockk<ClientApplicationVisibility>()
    private val stream = EventStream(events, json, mockk(), mockk(), visibility)

    @Test fun `при восстановлении и в живом потоке клиент получает только события доступных ему заявок`() {
        val company = UUID.randomUUID()
        val owner = CurrentUser(UUID.randomUUID(), Role.CLIENT, company, "Клиент")
        val personal = UUID.randomUUID()
        val other = UUID.randomUUID()
        fun event(id: Long, app: UUID) = ApplicationEvent(id, app, company, "UPDATED", null, null,
            ActorType.SYSTEM, null, null, "{}", OffsetDateTime.now())
        every { events.listSince(40, company, 500) } returns listOf(event(41, personal), event(42, other))
        every { visibility.visibleIds(owner, listOf(personal, other)) } returns setOf(personal)
        every { json.write(any()) } returns "{}"
        val emitter = stream.subscribe(owner, 40)
        // После отзыва уже открытая подписка не должна отправить очередное событие личной заявки.
        every { events.listSince(42, company, 500) } returns listOf(event(43, personal))
        every { visibility.visibleIds(owner, listOf(personal)) } returns emptySet()
        stream.reconcile()
        verify(exactly = 1) { json.write(match<StreamEvent> { it.eventId == 41L }) }
        verify(exactly = 1) { json.write(any()) }
        every { events.listSince(43, company, 500) } returns emptyList()
        stream.reconcile()
        verify(exactly = 1) { events.listSince(43, company, 500) }
        emitter.complete()
    }

    @Test fun `клиент без компании не получает глобальный журнал и не оставляет подписку`() {
        val user = CurrentUser(UUID.randomUUID(), Role.CLIENT, null, "Клиент")
        assertThatThrownBy { stream.subscribe(user, 0) }.isInstanceOf(ApiException::class.java)
            .hasMessage("Пользователь не привязан к компании")
        assertThat(stream.subscriberCount).isZero()
        verify(exactly = 0) { events.listSince(any(), any(), any()) }
    }

    @Test fun `восстановление клиентского потока всегда ограничено компанией`() {
        val company = UUID.randomUUID()
        every { events.listSince(42, company, 500) } returns emptyList()
        val emitter = stream.subscribe(CurrentUser(UUID.randomUUID(), Role.CLIENT, company, "Клиент"), 42)
        verify(exactly = 1) { events.listSince(42, company, 500) }
        emitter.complete()
    }

    @Test fun `глобальное восстановление потока разрешено только сотрудникам`() {
        every { events.listSince(42, null, 500) } returns emptyList()
        for (role in listOf(Role.UNDERWRITER, Role.HEAD)) stream.subscribe(CurrentUser(UUID.randomUUID(), role, null, "Банк"), 42).complete()
        verify(exactly = 2) { events.listSince(42, null, 500) }
    }
}
