package ru.smartcredit.api.document

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

@Repository
class DocumentPermissionRepository(private val jdbc: JdbcClient) {
    fun canReadApplication(applicationId: UUID, userId: UUID) = jdbc.sql(
        "select exists(select 1 from application_document_grants where application_id=:app and user_id=:user and revoked_at is null)",
    ).param("app", applicationId).param("user", userId).query(Boolean::class.java).single()

    fun canReadCompany(companyId: UUID, userId: UUID) = jdbc.sql(
        "select exists(select 1 from company_document_grants where company_id=:company and user_id=:user and revoked_at is null)",
    ).param("company", companyId).param("user", userId).query(Boolean::class.java).single()

    fun inHeadPortfolio(companyId: UUID, headId: UUID) = jdbc.sql(
        "select exists(select 1 from head_company_portfolio where company_id=:company and head_id=:head and revoked_at is null)",
    ).param("company", companyId).param("head", headId).query(Boolean::class.java).single()

    fun setApplicationGrant(applicationId: UUID, userId: UUID, grantedBy: UUID, enabled: Boolean) {
        if (enabled) jdbc.sql("""insert into application_document_grants(application_id,user_id,granted_by)
            values (:app,:user,:by) on conflict(application_id,user_id) do update set granted_by=:by,granted_at=now(),revoked_at=null""")
            .param("app", applicationId).param("user", userId).param("by", grantedBy).update()
        else jdbc.sql("update application_document_grants set revoked_at=now() where application_id=:app and user_id=:user and revoked_at is null")
            .param("app", applicationId).param("user", userId).update()
    }

    fun revokeAllApplicationGrants(applicationId: UUID) {
        jdbc.sql("update application_document_grants set revoked_at=now() where application_id=:app and revoked_at is null")
            .param("app", applicationId).update()
    }

    fun setCompanyGrant(companyId: UUID, userId: UUID, grantedBy: UUID, enabled: Boolean) {
        if (enabled) jdbc.sql("""insert into company_document_grants(company_id,user_id,granted_by)
            values (:company,:user,:by) on conflict(company_id,user_id) do update set granted_by=:by,granted_at=now(),revoked_at=null""")
            .param("company", companyId).param("user", userId).param("by", grantedBy).update()
        else jdbc.sql("update company_document_grants set revoked_at=now() where company_id=:company and user_id=:user and revoked_at is null")
            .param("company", companyId).param("user", userId).update()
    }

    fun setPortfolio(companyId: UUID, headId: UUID, grantedBy: UUID, enabled: Boolean) {
        if (enabled) jdbc.sql("""insert into head_company_portfolio(company_id,head_id,granted_by)
            values (:company,:head,:by) on conflict(company_id,head_id) do update set granted_by=:by,granted_at=now(),revoked_at=null""")
            .param("company", companyId).param("head", headId).param("by", grantedBy).update()
        else jdbc.sql("update head_company_portfolio set revoked_at=now() where company_id=:company and head_id=:head and revoked_at is null")
            .param("company", companyId).param("head", headId).update()
    }

    fun requireRole(userId: UUID, role: Role) {
        val matches = jdbc.sql("select exists(select 1 from users where id=:id and role=:role)")
            .param("id", userId).param("role", role.name).query(Boolean::class.java).single()
        if (!matches) throw NotFoundException("Пользователь не найден")
    }

    fun companyExists(companyId: UUID) = jdbc.sql("select exists(select 1 from companies where id=:id)")
        .param("id", companyId).query(Boolean::class.java).single()

    fun headHasApplicationPortfolioAccess(headId: UUID, applicationId: UUID) = jdbc.sql("""select exists(
        select 1 from applications a join head_company_portfolio p on p.company_id=a.company_id
        where a.id=:app and p.head_id=:head and p.revoked_at is null)""")
        .param("app", applicationId).param("head", headId).query(Boolean::class.java).single()

    fun requireAssigned(applicationId: UUID, userId: UUID) {
        val assigned = jdbc.sql("select assignee_id from applications where id=:app and status <> 'DRAFT' for update")
            .param("app", applicationId).query(UUID::class.java).optional().orElse(null)
        if (assigned != userId) throw NotFoundException("Заявка не найдена")
    }
}

@org.springframework.stereotype.Service
class DocumentPermissionService(private val permissions: DocumentPermissionRepository) {
    @Transactional
    fun setAnalystAccess(actor: CurrentUser, applicationId: UUID, analystId: UUID, enabled: Boolean) {
        requireHead(actor)
        if (!permissions.headHasApplicationPortfolioAccess(actor.id, applicationId)) throw NotFoundException("Заявка не найдена")
        permissions.requireRole(analystId, Role.UNDERWRITER)
        permissions.requireAssigned(applicationId, analystId)
        permissions.setApplicationGrant(applicationId, analystId, actor.id, enabled)
    }

    @Transactional
    fun setHeadCompanyAccess(actor: CurrentUser, companyId: UUID, headId: UUID, enabled: Boolean) {
        requireHead(actor)
        if (!permissions.inHeadPortfolio(companyId, actor.id)) throw NotFoundException("Компания не найдена")
        permissions.requireRole(headId, Role.HEAD)
        if (enabled && !permissions.inHeadPortfolio(companyId, headId)) throw NotFoundException("Компания не найдена")
        permissions.setCompanyGrant(companyId, headId, actor.id, enabled)
    }

    @Transactional
    fun setPortfolio(actor: CurrentUser, companyId: UUID, headId: UUID, enabled: Boolean) {
        requireHead(actor)
        permissions.requireRole(headId, Role.HEAD)
        if (enabled && !permissions.companyExists(companyId)) throw NotFoundException("Компания не найдена")
        permissions.setPortfolio(companyId, headId, actor.id, enabled)
        if (!enabled) permissions.setCompanyGrant(companyId, headId, actor.id, false)
    }

    private fun requireHead(actor: CurrentUser) {
        if (actor.role != Role.HEAD) throw NotFoundException("Пользователь не найден")
    }
}
