package ru.smartcredit.api.feed

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.fns.EntityKind
import tools.jackson.databind.JsonNode
import java.time.OffsetDateTime
import java.util.UUID

@Transactional
class FeedContentTest : ApiTest() {
    @Autowired private lateinit var content: FeedContentQuery
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var users: UserRepository

    @Test
    fun `материалы отбираются по приоритету и числу причин до ограничения восьмью карточками`() {
        val base = jdbc.sql("select coalesce(max(priority), 0) from content_items").query(Int::class.java).single() + 10000
        val universal = (0..7).map { insert(base + 100 + it, "{}", it) }
        val targeted = insert(base + 90,
            """{"kinds":["IP"],"sections":["G"],"stages":["DRAFT"],"smb":["MICRO"],"bankClient":true}""", -1)
        val excluded = insert(base + 1000, """{"kinds":["UL"]}""", 100)
        val context = FeedContext(EntityKind.IP, 'G', "MICRO", true, null, setOf("DRAFT"), emptyList(), "47.11")

        val cards = content.cards(context)

        assertThat(cards.map { it.key }).containsExactlyElementsOf(
            (listOf(targeted) + universal.drop(1).reversed()).map { "content:$it" },
        )
        assertThat(cards.map { it.key }).doesNotContain("content:$excluded", "content:${universal.first()}")
        assertThat(cards.first().why).hasSize(5)
        assertThat(cards[1].why).containsExactly("Полезно всем клиентам")
    }

    @Test
    fun `прочтение материала идемпотентно и изолировано между пользователями`() {
        val priority = jdbc.sql("select coalesce(max(priority), 0) from content_items").query(Int::class.java).single() + 10000
        val id = insert(priority, "{}", 0)
        val key = "content:$id"
        val coffee = tokenFor("demo-coffee")
        val metal = tokenFor("demo-metal")
        assertThat(card(coffee, key).get("read").asBoolean()).isFalse()
        assertThat(card(metal, key).get("read").asBoolean()).isFalse()

        repeat(2) {
            mvc.post("/api/v1/client/feed/$key/read") { header("Authorization", "Bearer $coffee") }
                .andExpect { status { isOk() } }
        }

        assertThat(card(coffee, key).get("read").asBoolean()).isTrue()
        assertThat(card(metal, key).get("read").asBoolean()).isFalse()
        assertThat(jdbc.sql("select count(*) from feed_reads where user_id = :user and item_key = :key")
            .param("user", users.findByLogin("demo-coffee")!!.id).param("key", key).query(Long::class.java).single())
            .isEqualTo(1)
    }

    private fun insert(priority: Int, targeting: String, day: Int): UUID {
        val id = UUID.randomUUID()
        jdbc.sql("""insert into content_items (id, kind, title, body, targeting, priority, published_at)
            values (:id, 'TIP', 'Совет для бизнеса', 'Текст совета', cast(:targeting as jsonb), :priority, :at)""")
            .param("id", id).param("targeting", targeting).param("priority", priority)
            .param("at", OffsetDateTime.parse("2100-01-01T00:00:00Z").plusDays(day.toLong())).update()
        return id
    }

    private fun card(token: String, key: String): JsonNode {
        val body = mvc.get("/api/v1/client/feed") { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val cards = mapper.readTree(body).get("cards")
        return (0 until cards.size()).map { cards.get(it) }.single { it.get("key").asString() == key }
    }
}
