package ru.smartcredit.api.feed

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/** Прочтение привязано к пользователю; повторная отметка не создаёт вторую запись. */
@Repository
internal class FeedReadRepository(private val jdbc: JdbcClient) {
    fun keys(userId: UUID): Set<String> =
        jdbc.sql("select item_key from feed_reads where user_id = :user").param("user", userId)
            .query(String::class.java).list().filterNotNull().toSet()

    fun mark(userId: UUID, key: String) {
        jdbc.sql("insert into feed_reads (user_id, item_key) values (:user, :key) on conflict do nothing")
            .param("user", userId).param("key", key.take(100)).update()
    }
}
