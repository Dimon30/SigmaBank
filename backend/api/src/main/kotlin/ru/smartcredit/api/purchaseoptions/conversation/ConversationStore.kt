package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.document.DocumentVault
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

@Repository
internal class ConversationStore(private val jdbc: JdbcClient, private val json: Jsonb, private val vault: DocumentVault) {
    // The app row also exists before the first turn. This serializes concurrent first messages.
    fun lock(key: ConversationKey) {
        jdbc.sql("select id from applications where company_id=:company and id=:app for update")
            .param("company", key.companyId).param("app", key.applicationId).query(UUID::class.java).single()
    }

    fun last(key: ConversationKey): StoredTurn? = select(key, "order by turn_no desc limit 1")
        .query { rs, _ -> decode(rs, key) }.optional().orElse(null)

    fun recent(key: ConversationKey): List<StoredTurn> =
        select(key, "order by turn_no desc limit 3").query { rs, _ -> decode(rs, key) }.list().asReversed()

    fun history(key: ConversationKey): List<StoredTurn> =
        select(key, "order by turn_no").query { rs, _ -> decode(rs, key) }.list()

    fun find(key: ConversationKey, requestId: UUID): StoredTurn? = select(key, "and request_id=:request")
        .param("request", requestId).query { rs, _ -> decode(rs, key) }.optional().orElse(null)

    private fun select(key: ConversationKey, suffix: String) =
        jdbc.sql("select * from purchase_option_turns where company_id=:company and application_id=:app " + suffix)
            .param("company", key.companyId).param("app", key.applicationId)

    fun append(turn: TurnBody) {
        val sealed = vault.seal(json.write(turn).toByteArray(Charsets.UTF_8), byteArrayOf())
        jdbc.sql("""insert into purchase_option_turns
            (company_id, application_id, turn_no, request_id, author_id, revision, ciphertext, wrapped_key)
            values (:company, :app, :number, :request, :author, :revision, :ciphertext, :wrappedKey)""")
            .param("company", turn.key.companyId).param("app", turn.key.applicationId)
            .param("number", turn.number).param("request", turn.requestId).param("author", turn.authorId)
            .param("revision", turn.revision).param("ciphertext", sealed.file).param("wrappedKey", sealed.wrappedKey).update()
    }

    private fun decode(rs: ResultSet, key: ConversationKey): StoredTurn {
        val bytes = vault.openFile(rs.getBytes("ciphertext"), rs.getBytes("wrapped_key"))
        val body = json.read(bytes.toString(Charsets.UTF_8), TurnBody::class.java)
        check(body.key == key && body.number == rs.getLong("turn_no") &&
            body.authorId == rs.getObject("author_id", UUID::class.java) &&
            body.requestId == rs.getObject("request_id", UUID::class.java) && body.revision == rs.getString("revision")) {
            "Invalid encrypted conversation record"
        }
        return StoredTurn(rs.getObject("created_at", OffsetDateTime::class.java), body)
    }
}
