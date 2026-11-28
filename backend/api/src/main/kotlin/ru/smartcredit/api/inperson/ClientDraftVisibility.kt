package ru.smartcredit.api.inperson

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ClientApplicationVisibility

import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.authority.CompanyAuthority
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.config.AppProperties
import java.util.UUID

/** Единая клиентская проверка для чтения, команд, упорядоченных выборок и доставки событий. */
@Component
internal class ClientDraftVisibility(
    private val applications: ApplicationRepository,
    private val jdbc: JdbcClient,
    private val authority: CompanyAuthority,
    private val props: AppProperties,
) : ClientApplicationVisibility {
    override fun listVisible(user: CurrentUser): List<Application> = applications.listVisible(user, props.demoMode)

    override fun visibleIds(user: CurrentUser, appIds: Collection<UUID>): Set<UUID> {
        if (appIds.isEmpty() || user.role != Role.CLIENT || user.companyId == null) return emptySet()
        return jdbc.sql("""select id from applications where company_id = :company and id in (:ids)
            and client_application_visible(id, :user, :company, :demo)""")
            .param("company", user.companyId).param("user", user.id).param("demo", props.demoMode)
            .param("ids", appIds).query(UUID::class.java).list().filterNotNull().toSet()
    }

    override fun canRead(user: CurrentUser, application: Application): Boolean =
        user.companyId == application.companyId && visibleIds(user, listOf(application.id)).isNotEmpty()

    override fun requireVisible(user: CurrentUser, id: UUID) = check(user, id, submitting = false)

    override fun requireForSubmission(user: CurrentUser, id: UUID) = check(user, id, submitting = true)

    private fun check(user: CurrentUser, id: UUID, submitting: Boolean) {
        val company = user.companyId?.takeIf { user.role == Role.CLIENT } ?: throw missing()
        val access = jdbc.sql("""select client_application_visible(:id, :user, :company, :demo) as visible,
            exists (select 1 from sales_referrals f join in_person_drafts d on d.id = f.id
                join applications a on a.id = f.application_id
                where a.id = :id and a.applicant_id = :user and a.company_id = :company) as personal""")
            .param("id", id).param("user", user.id).param("company", company).param("demo", props.demoMode)
            .query { rs, _ -> Access(rs.getBoolean("visible"), rs.getBoolean("personal")) }.single()
        val writing = TransactionSynchronizationManager.isActualTransactionActive() &&
            !TransactionSynchronizationManager.isCurrentTransactionReadOnly()
        if (access.visible && (!access.personal || !writing || authority.isConfirmedForUpdate(user))) return
        if (submitting && access.personal) {
            throw ApiException(HttpStatus.FORBIDDEN, "AUTHORITY_REQUIRED",
                "Банк должен подтвердить ваши полномочия для отправки этой заявки")
        }
        throw missing()
    }

    private data class Access(val visible: Boolean, val personal: Boolean)
    private fun missing() = NotFoundException("Заявка не найдена")
}
