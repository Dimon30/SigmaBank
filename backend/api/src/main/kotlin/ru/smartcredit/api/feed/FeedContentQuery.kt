package ru.smartcredit.api.feed

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.Jsonb
import java.time.OffsetDateTime
import java.util.UUID

/** Материалы: совместимость профиля, ранжирование и ограничение количества карточек. */
@Service
internal class FeedContentQuery(private val jdbc: JdbcClient, private val json: Jsonb) {
    fun cards(ctx: FeedContext): List<FeedCard> {
        val items = jdbc.sql("select * from content_items order by published_at desc").query { rs, _ ->
            FeedContentItem(
                rs.getObject("id", UUID::class.java), FeedKind.valueOf(rs.getString("kind")), rs.getString("title"),
                rs.getString("body"), rs.getString("link"), rs.getString("link_title"),
                json.mapper.readValue(rs.getString("targeting"), Map::class.java) as Map<String, Any?>,
                rs.getInt("priority"), rs.getObject("published_at", OffsetDateTime::class.java),
            )
        }.list()

        return items.mapNotNull { item -> FeedTargetingPolicy.match(item.targeting, ctx)?.let { item to it } }
            .sortedByDescending { (item, why) -> item.priority + why.size * 20 }
            .take(8)
            .map { (item, why) ->
                FeedCard("content:${item.id}", item.kind, item.title, item.body, item.link, item.linkTitle, item.publishedAt,
                    pinned = false, read = false, why = why.ifEmpty { listOf("Полезно всем клиентам") })
            }
    }

}
