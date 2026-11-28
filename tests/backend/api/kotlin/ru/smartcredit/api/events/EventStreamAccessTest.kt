package ru.smartcredit.api.events

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.Jsonb
import java.util.UUID

class EventStreamAccessTest {
    private val events = mockk<EventRepository>()
    private val stream = EventStream(events, mockk<Jsonb>(), mockk(), mockk())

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
