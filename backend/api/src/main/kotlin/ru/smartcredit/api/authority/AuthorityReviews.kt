package ru.smartcredit.api.authority

import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

enum class AuthorityStatus { PENDING, CONFIRMED, REVOKED }
enum class AuthorityAction(val target: AuthorityStatus) { CONFIRM(AuthorityStatus.CONFIRMED), REVOKE(AuthorityStatus.REVOKED) }
data class AuthorityDecision(val action: AuthorityAction, val version: Int)
data class CompanyAuthorityCase(
    val id: UUID, val companyName: String, val inn: String, val representativeName: String,
    val position: String, val status: AuthorityStatus, val version: Int,
)
data class CompanyAuthorityPage(val items: List<CompanyAuthorityCase>, val hasNext: Boolean)

@Service
class AuthorityReviews(private val jdbc: JdbcClient) {
    fun list(user: CurrentUser, status: AuthorityStatus, page: Int): CompanyAuthorityPage {
        requireReviewer(user)
        if (page !in 0..1_000_000) throw BadRequestException("BAD_PAGE", "Некорректный номер страницы")
        val rows = jdbc.sql("""$SELECT_CASE and a.status=:status
            order by a.created_at,a.id limit :limit offset :offset""")
            .param("reviewer", user.id).param("status", status.name)
            .param("limit", PAGE_SIZE + 1).param("offset", page * PAGE_SIZE).query(mapper).list()
        return CompanyAuthorityPage(rows.take(PAGE_SIZE), rows.size > PAGE_SIZE)
    }

    @Transactional
    fun decide(user: CurrentUser, id: UUID, decision: AuthorityDecision): CompanyAuthorityCase {
        requireReviewer(user)
        val current = jdbc.sql("$SELECT_CASE and a.id=:id for update of a")
            .param("reviewer", user.id).param("id", id).query(mapper).optional()
            .orElseThrow { NotFoundException("Проверка не найдена") }
        if (decision.version != current.version) throw ConflictException("STALE_AUTHORITY", "Статус изменился. Обновите список.")
        val target = decision.action.target
        if (target == current.status || (target == AuthorityStatus.REVOKED && current.status != AuthorityStatus.CONFIRMED)) {
            throw ConflictException("BAD_AUTHORITY_TRANSITION", "Действие недоступно для текущего статуса")
        }
        val next = current.copy(status = target, version = current.version + 1)
        jdbc.sql("""update company_authorities set status=:status,version=:version,reviewer_id=:reviewer,
            fixture_confirmation=false where id=:id""").param("id", id).param("status", target.name)
            .param("version", next.version).param("reviewer", user.id).update()
        jdbc.sql("""insert into company_authority_decisions(authority_id,version,confirmed,reviewer_id)
            values(:id,:version,:confirmed,:reviewer)""").param("id", id).param("version", next.version)
            .param("confirmed", target == AuthorityStatus.CONFIRMED).param("reviewer", user.id).update()
        return next
    }

    private fun requireReviewer(user: CurrentUser) {
        if (user.role != Role.HEAD) throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Недостаточно полномочий")
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val SELECT_CASE = """select a.id,c.inn,coalesce(c.short_name,c.full_name,c.brand,c.inn) as company_name,
            u.full_name,coalesce(u.position,'') as position,a.status,a.version from company_authorities a
            join companies c on a.company_id=c.id
            join users u on a.representative_id=u.id and u.company_id=c.id and u.role='CLIENT'
            left join users assigned on assigned.id=a.reviewer_id and assigned.role='HEAD'
            join users reviewer on reviewer.id=:reviewer and reviewer.role='HEAD'
            where coalesce(assigned.id,authority_reviewer(a.representative_id))=reviewer.id"""
        val mapper = RowMapper { rs, _ -> CompanyAuthorityCase(
            rs.getObject("id", UUID::class.java), rs.getString("company_name"), rs.getString("inn"),
            rs.getString("full_name"), rs.getString("position"), AuthorityStatus.valueOf(rs.getString("status")), rs.getInt("version"),
        ) }
    }
}
