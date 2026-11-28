package ru.smartcredit.api.auth

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.ApiException
import org.springframework.http.HttpStatus
import java.util.UUID

enum class Role { CLIENT, UNDERWRITER, HEAD, SALES_AGENT }

data class User(
    val id: UUID,
    val login: String,
    val passwordHash: String,
    val role: Role,
    val fullName: String,
    val position: String?,
    val companyId: UUID?,
    val demoScenario: String?,
    val demoOrder: Int?,
    val phone: String? = null,
    val email: String? = null,
    /** Когда пользователь дал согласие на обработку персональных данных (при регистрации). */
    val pdConsentAt: java.time.OffsetDateTime? = null,
)

/** Текущий пользователь из JWT. */
data class CurrentUser(val id: UUID, val role: Role, val companyId: UUID?, val name: String) {
    val isEmployee: Boolean get() = role == Role.UNDERWRITER || role == Role.HEAD

    /** Компания клиента: у клиента она есть всегда (ограничение в БД). */
    fun requireCompany(): UUID = companyId
        ?: throw ApiException(HttpStatus.FORBIDDEN, "NO_COMPANY", "Пользователь не привязан к компании")

    companion object {
        fun from(jwt: Jwt) = CurrentUser(
            id = UUID.fromString(jwt.subject),
            role = Role.valueOf(jwt.getClaimAsString("role") ?: error("В токене нет роли")),
            companyId = jwt.getClaimAsString("companyId")?.let(UUID::fromString),
            name = jwt.getClaimAsString("name") ?: "",
        )
    }
}

@Repository
class UserRepository(private val jdbc: JdbcClient) {
    private val mapper = RowMapper { rs, _ ->
        User(
            id = rs.getObject("id", UUID::class.java),
            login = rs.getString("login"),
            passwordHash = rs.getString("password_hash"),
            role = Role.valueOf(rs.getString("role")),
            fullName = rs.getString("full_name"),
            position = rs.getString("position"),
            companyId = rs.getObject("company_id", UUID::class.java),
            demoScenario = rs.getString("demo_scenario"),
            demoOrder = rs.getObject("demo_order", Integer::class.java)?.toInt(),
            phone = rs.getString("phone"),
            email = rs.getString("email"),
            pdConsentAt = rs.getObject("pd_consent_at", java.time.OffsetDateTime::class.java),
        )
    }

    fun findByLogin(login: String): User? =
        jdbc.sql("select * from users where lower(login) = lower(:login)").param("login", login)
            .query(mapper).optional().orElse(null)

    fun findById(id: UUID): User? =
        jdbc.sql("select * from users where id = :id").param("id", id).query(mapper).optional().orElse(null)

    fun findByEmail(email: String): User? =
        jdbc.sql("select * from users where lower(email) = lower(:email)").param("email", email)
            .query(mapper).optional().orElse(null)

    fun updateProfile(id: UUID, fullName: String, position: String?, phone: String, email: String): User? {
        jdbc.sql("update users set full_name=:name, position=:position, phone=:phone, email=:email where id=:id")
            .param("id", id).param("name", fullName).param("position", position).param("phone", phone).param("email", email)
            .update()
        return findById(id)
    }

    fun countClients(companyId: UUID): Long =
        jdbc.sql("select count(*) from users where company_id = :company and role = 'CLIENT'").param("company", companyId)
            .query(Long::class.java).single()

    fun findDemoAccounts(): List<User> =
        jdbc.sql("select * from users where demo_order is not null order by demo_order").query(mapper).list()

    /** false — логин уже занят (вставка пропущена). */
    fun insert(user: User): Boolean =
        jdbc.sql(
            """
            insert into users (id, login, password_hash, role, full_name, position, company_id, demo_scenario, demo_order,
                phone, email, pd_consent_at)
            values (:id, :login, :hash, :role, :name, :position, :company, :scenario, :order, :phone, :email, :consent)
            on conflict (login) do nothing
            """,
        )
            .param("id", user.id).param("login", user.login).param("hash", user.passwordHash)
            .param("role", user.role.name).param("name", user.fullName).param("position", user.position)
            .param("company", user.companyId).param("scenario", user.demoScenario).param("order", user.demoOrder)
            .param("phone", user.phone).param("email", user.email).param("consent", user.pdConsentAt)
            .update() == 1
}
