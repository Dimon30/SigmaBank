package ru.smartcredit.api.authority

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.config.AppProperties

/** Полномочия проверяются для представителя и компании из банковской сессии на момент запроса. */
@Service
class CompanyAuthority(private val jdbc: JdbcClient, private val props: AppProperties) {
    fun isConfirmed(user: CurrentUser): Boolean = confirmed(user, lock = false)

    /** Команда удерживает разрешение до фиксации своих изменений. Отзыв пользуется той же строкой. */
    @Transactional(propagation = Propagation.MANDATORY)
    fun isConfirmedForUpdate(user: CurrentUser): Boolean = confirmed(user, lock = true)

    private fun confirmed(user: CurrentUser, lock: Boolean): Boolean {
        if (user.role != Role.CLIENT || user.companyId == null) return false
        val locking = if (lock) " for share of a" else ""
        return jdbc.sql("""select a.status='CONFIRMED' and (not a.fixture_confirmation or :demo) as allowed
            from company_authorities a join users u on u.id=a.representative_id and u.company_id=a.company_id
            where a.representative_id=:user and a.company_id=:company and u.role='CLIENT'""" + locking)
            .param("user", user.id).param("company", user.companyId).param("demo", props.demoMode)
            .query(Boolean::class.javaObjectType).optional().orElse(false)
    }
}
