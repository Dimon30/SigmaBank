package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.inperson.InPersonDraftRequest
import ru.smartcredit.api.inperson.InPersonDrafts
import ru.smartcredit.api.product.Purpose
import java.util.UUID

@Transactional
class DocumentPersonalAccessTest : ApiTest() {
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var drafts: InPersonDrafts
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var access: DocumentAccess

    @Test
    fun `документы принятой очной заявки доступны только заявителю с действующим подтверждением`() {
        val fixture = users.findByLogin("demo-metal")!!
        fun current(u: User) = CurrentUser(u.id, u.role, u.companyId, u.fullName)
        val owner = current(fixture)
        val agent = current(users.findByLogin("demo-agent")!!)
        val request = InPersonDraftRequest("0199100220", true, "EXPRESS", Purpose.WORKING_CAPITAL, 1_000_000.toBigDecimal(), 24)
        val draft = drafts.create(agent, UUID.randomUUID(), request)
        val id = drafts.accept(owner, draft.id).applicationId
        val personal = access.loadForDownload(owner, id)
        assertThat(access.canSeeDocumentMetadata(owner, personal)).isTrue()
        assertThat(access.lockForUpload(owner, id).id).isEqualTo(id)

        val colleague = fixture.copy(id = UUID.randomUUID(), login = "doc-personal-colleague", email = null,
            demoOrder = null, demoScenario = null)
        users.insert(colleague)
        jdbc.sql("update company_authorities set status='CONFIRMED' where representative_id=:id")
            .param("id", colleague.id).update()
        fun assertHidden(actor: CurrentUser) {
            assertThrows<NotFoundException> { access.loadForClient(actor, id) }
            assertThrows<NotFoundException> { access.loadForDownload(actor, id) }
            assertThrows<NotFoundException> { access.lockForDeletion(actor, id) }
            assertThat(access.canSeeDocumentMetadata(actor, personal)).isFalse()
        }
        assertHidden(current(colleague))
        jdbc.sql("update company_authorities set status='REVOKED' where representative_id=:id")
            .param("id", owner.id).update()
        assertHidden(owner)
    }
}
