package ru.smartcredit.api.feed

import ru.smartcredit.fns.EntityKind
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

enum class FeedKind { NEXT_STEP, OFFER, EVENT, NEWS, TIP }

/** Карточка ленты. why — почему клиент её видит (прозрачность персонализации). */
data class FeedCard(
    val key: String,
    val kind: FeedKind,
    val title: String,
    val body: String,
    val link: String?,
    val linkTitle: String?,
    val at: OffsetDateTime,
    val pinned: Boolean,
    val read: Boolean,
    val why: List<String>,
)

/** Для кого подобрана лента — показываем клиенту. */
data class FeedProfile(val segments: List<String>)

data class FeedResponse(val profile: FeedProfile, val cards: List<FeedCard>)

internal data class FeedContentItem(
    val id: UUID, val kind: FeedKind, val title: String, val body: String, val link: String?, val linkTitle: String?,
    val targeting: Map<String, Any?>, val priority: Int, val publishedAt: OffsetDateTime,
)

internal data class FeedContext(
    val kind: EntityKind,
    val section: Char?,
    val smb: String?,
    val bankClient: Boolean?,
    val turnover: BigDecimal?,
    val stages: Set<String>,
    val labels: List<String>,
    val okved: String?,
)

