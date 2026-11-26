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
        val companyId = UUID.randomUUID()
        val user = CurrentUser(UUID.randomUUID(), Role.CLIENT, companyId, "Клиент")
        val company = mockk<Company> { every { id } returns companyId }
        val companies = mockk<CompanyRepository> { every { findById(companyId) } returns company }
        val applications = mockk<ApplicationRepository> { every { listByCompany(companyId) } returns emptyList() }
        val reads = mockk<FeedReadRepository> { every { keys(user.id) } returns setOf("step", "content") }
        val ctx = FeedContext(EntityKind.IP, null, null, null, null, setOf("NONE"), listOf("ИП"), null)
        val contexts = mockk<FeedContextQuery> { every { read(company, emptyList()) } returns ctx }
        val applicationCards = mockk<ApplicationFeedCards> {
            every { nextSteps(emptyList()) } returns listOf(card("step", 0, true))
            every { offers(ctx, emptyList()) } returns listOf(card("offer", 2))
            every { recentEvents(emptyList()) } returns listOf(card("event", 1))
        }
        val content = mockk<FeedContentQuery> { every { cards(ctx) } returns listOf(card("content", 2)) }

        val result = FeedService(companies, applications, reads, contexts, applicationCards, content).feed(user)

        assertThat(result.cards.map { it.key }).containsExactly("step", "offer", "content", "event")
        assertThat(result.cards.filter { it.read }.map { it.key }).containsExactly("step", "content")
        assertThat(result.profile.segments).containsExactly("ИП")
    }

    private fun card(key: String, day: Int, pinned: Boolean = false) = FeedCard(
        key, FeedKind.TIP, "Карточка", "Текст", null, null,
        OffsetDateTime.parse("2026-01-01T00:00:00Z").plusDays(day.toLong()), pinned, false, emptyList(),
    )
}
