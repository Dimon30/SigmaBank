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
import ru.smartcredit.api.config.AppProperties
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class EventStreamCapacityTest {
    private val events = mockk<EventRepository> {
        every { listSince(any(), any(), any()) } returns emptyList()
    }
    private fun stream(total: Int = 16, perUser: Int = 2) = EventStream(events, mockk(), mockk(), mockk(), mockk(),
        AppProperties(events = AppProperties.Events(total, perUser)))
    private fun user() = CurrentUser(UUID.randomUUID(), Role.CLIENT, UUID.randomUUID(), "Тест")

    @Test fun `concurrent reconnects reserve slots atomically before journal queries`() {
        val stream = stream()
        val user = user()
        Executors.newFixedThreadPool(16).use { pool ->
            val accepted = pool.invokeAll((1..64).map { Callable {
                try { stream.subscribe(user, 0); true } catch (e: ApiException) {
                    assertThat(e.status.value()).isEqualTo(429)
                    false
                }
            } }).count { it.get() }
            assertThat(accepted).isEqualTo(2)
        }
        assertThat(stream.subscriberCount).isEqualTo(2)
        verify(exactly = 2) { events.listSince(any(), any(), any()) }
    }

    @Test fun `global limit applies across users`() {
        val stream = stream(4, 2)
        repeat(4) { stream.subscribe(user(), 0) }
        assertThatThrownBy { stream.subscribe(user(), 0) }.isInstanceOf(ApiException::class.java)
        assertThat(stream.subscriberCount).isEqualTo(4)
    }

    @Test fun `reserved subscription is invisible to scheduler until initial cursor is read`() {
        val stream = stream()
        every { events.latestId() } answers { stream.reconcile(); 42L }
        stream.subscribe(user(), null)
        verify(exactly = 0) { events.listSince(0, any(), any()) }
        verify(exactly = 1) { events.listSince(42, any(), any()) }
        stream.reconcile()
        verify(exactly = 2) { events.listSince(42, any(), any()) }
    }

    @Test fun `journal failure does not leak capacity`() {
        val stream = stream(1, 1)
        every { events.listSince(any(), any(), any()) } throws IllegalStateException("DB unavailable")
        assertThatThrownBy { stream.subscribe(user(), 0) }.isInstanceOf(IllegalStateException::class.java)
        assertThat(stream.subscriberCount).isZero()
        every { events.listSince(any(), any(), any()) } returns emptyList()
        stream.subscribe(user(), 0)
        assertThat(stream.subscriberCount).isEqualTo(1)
    }

    @Test fun `expired subscriptions release user and global slots on heartbeat`() {
        val stream = stream(1, 1)
        stream.subscribe(user(), 0, Instant.EPOCH)
        stream.heartbeat()
        assertThat(stream.subscriberCount).isZero()
        stream.subscribe(user(), 0)
        assertThat(stream.subscriberCount).isEqualTo(1)
    }
}
