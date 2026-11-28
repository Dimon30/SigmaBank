package ru.smartcredit.api.common

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * Идемпотентность команд по заголовку Idempotency-Key.
 * Ключ фиксируется в той же транзакции, что и сама операция: если операция упала — ключ не сохранится
 * и клиент сможет повторить запрос; повтор с уже использованным ключом операцию не выполняет.
 */
@Service
class Idempotency(private val jdbc: JdbcClient) {

    /** true — ключ новый, операцию нужно выполнить; false — это повтор. Вызывать внутри транзакции операции. */
    fun claim(userId: UUID, key: String, operation: String): Boolean {
        if (key.isBlank() || key.length > 100) throw BadRequestException("BAD_IDEMPOTENCY_KEY", "Некорректный Idempotency-Key")
        val inserted = jdbc.sql(
            """
            insert into idempotency_keys (user_id, key, operation, response_status)
            values (:user, :key, :operation, 200)
            on conflict (user_id, key) do nothing
            """,
        ).param("user", userId).param("key", key).param("operation", operation).update()
        if (inserted == 1) return true
        val previous = jdbc.sql("select operation from idempotency_keys where user_id = :user and key = :key")
            .param("user", userId).param("key", key).query(String::class.java).single()
        if (previous != operation) {
            throw ConflictException("IDEMPOTENCY_KEY_REUSED", "Этот Idempotency-Key уже использован для другой операции")
        }
        return false
    }

    /** Stores the result needed to replay a successful draft creation after a lost HTTP response. */
    fun storeApplicationId(userId: UUID, key: String, operation: String, applicationId: UUID) {
        jdbc.sql("""update idempotency_keys set response_body = jsonb_build_object('applicationId', :applicationId)
            where user_id = :user and key = :key and operation = :operation""")
            .param("applicationId", applicationId).param("user", userId).param("key", key).param("operation", operation).update()
    }

    fun applicationId(userId: UUID, key: String, operation: String): UUID? =
        jdbc.sql("""select (response_body ->> 'applicationId')::uuid from idempotency_keys
            where user_id = :user and key = :key and operation = :operation""")
            .param("user", userId).param("key", key).param("operation", operation)
            .query(UUID::class.java).optional().orElse(null)
}
