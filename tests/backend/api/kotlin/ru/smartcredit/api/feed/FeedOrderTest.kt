package ru.smartcredit.api.feed

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.company.Company
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.EntityKind
import java.time.OffsetDateTime
import java.util.UUID

class FeedOrderTest {
    @Test
    fun `закреплённые карточки идут первыми затем даты по убыванию с устойчивым порядком при равенстве`() {
        val result = FeedCardOrder.response(listOf("ИП"), listOf(card("step", 0, true), card("offer", 2),
            card("event", 1), card("content", 2)), setOf("step", "content"))

        assertThat(result.cards.map { it.key }).containsExactly("step", "offer", "content", "event")
        assertThat(result.cards.filter { it.read }.map { it.key }).containsExactly("step", "content")
        assertThat(result.profile.segments).containsExactly("ИП")
    }

    private fun card(key: String, day: Int, pinned: Boolean = false) = FeedCard(
        key, FeedKind.TIP, "Карточка", "Текст", null, null,
        OffsetDateTime.parse("2026-01-01T00:00:00Z").plusDays(day.toLong()), pinned, false, emptyList(),
    )
}
