package ru.smartcredit.api.document

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@Repository
class DocumentReadAudit(private val jdbc: JdbcClient) {
    fun record(user: CurrentUser, applicationId: UUID, documentId: UUID, result: String) {
        jdbc.sql("insert into document_read_audit(user_id, application_id, document_id, result) values (:user, :app, :doc, :result)")
            .param("user", user.id).param("app", applicationId).param("doc", documentId).param("result", result).update()
    }
}
