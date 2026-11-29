package ru.smartcredit.api.application

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.Year
import java.util.UUID

data class Application(
    val id: UUID,
    val number: String,
    val companyId: UUID,
    val applicantId: UUID,
    val productId: UUID?,
    val status: ApplicationStatus,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purpose: Purpose?,
    val purposeDescription: String?,
    /** Данные мастера заявки (jsonb): финансы, обеспечение, поручительство, подтверждения. */
    val form: String,
    val bkiConsentAt: OffsetDateTime?,
    val submittedAt: OffsetDateTime?,
    val decidedAt: OffsetDateTime?,
    val assigneeId: UUID?,
    val version: Long,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
)

/** Изменяемые в черновике поля. */
data class DraftChanges(
    val productId: UUID?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purpose: Purpose?,
    val purposeDescription: String?,
    val form: String,
    val bkiConsentAt: OffsetDateTime?,
)

@Repository
class ApplicationRepository(private val jdbc: JdbcClient) {
    private val mapper = RowMapper { rs, _ ->
        Application(
            id = rs.getObject("id", UUID::class.java),
            number = rs.getString("number"),
            companyId = rs.getObject("company_id", UUID::class.java),
            applicantId = rs.getObject("applicant_id", UUID::class.java),
            productId = rs.getObject("product_id", UUID::class.java),
            status = ApplicationStatus.valueOf(rs.getString("status")),
            amount = rs.getBigDecimal("amount"),
            termMonths = rs.getObject("term_months", Integer::class.java)?.toInt(),
            purpose = rs.getString("purpose")?.let(Purpose::valueOf),
            purposeDescription = rs.getString("purpose_description"),
            form = rs.getString("form"),
            bkiConsentAt = rs.getObject("bki_consent_at", OffsetDateTime::class.java),
            submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java),
            decidedAt = rs.getObject("decided_at", OffsetDateTime::class.java),
            assigneeId = rs.getObject("assignee_id", UUID::class.java),
            version = rs.getLong("version"),
            createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
            updatedAt = rs.getObject("updated_at", OffsetDateTime::class.java),
        )
    }

    fun nextNumber(): String {
        val seq = jdbc.sql("select nextval('application_number_seq')").query(Long::class.java).single()
        return "КЗ-${Year.now().value}-${seq.toString().padStart(6, '0')}"
    }

    fun insert(app: Application) {
        jdbc.sql(
            """
            insert into applications (id, number, company_id, applicant_id, product_id, status, amount, term_months,
                                      purpose, purpose_description, form)
            values (:id, :number, :company, :applicant, :product, :status, :amount, :term, :purpose, :description,
                    cast(:form as jsonb))
            """,
        )
            .param("id", app.id).param("number", app.number).param("company", app.companyId)
            .param("applicant", app.applicantId).param("product", app.productId).param("status", app.status.name)
            .param("amount", app.amount).param("term", app.termMonths).param("purpose", app.purpose?.name)
            .param("description", app.purposeDescription).param("form", app.form)
            .update()
    }

    fun findById(id: UUID): Application? =
        jdbc.sql("select * from applications where id = :id").param("id", id).query(mapper).optional().orElse(null)

    /** Блокировка короткой команды документов; распознавание и файловый ввод-вывод выполняются вне неё. */
    fun lockById(id: UUID): Application? =
        jdbc.sql("select * from applications where id = :id for update").param("id", id).query(mapper).optional().orElse(null)

    fun listVisible(user: CurrentUser, demo: Boolean): List<Application> =
        jdbc.sql("""select * from applications where company_id = :company
            and client_application_visible(id, :user, :company, :demo) order by created_at desc""")
            .param("company", user.requireCompany()).param("user", user.id).param("demo", demo).query(mapper).list()

    fun listByCompany(companyId: UUID): List<Application> =
        jdbc.sql("select * from applications where company_id = :company order by created_at desc")
            .param("company", companyId).query(mapper).list()

    /** Назначение специалиста; выполняется в транзакции сценария вместе с событием истории. */
    fun assign(id: UUID, assigneeId: UUID) {
        jdbc.sql("update applications set assignee_id = :user, updated_at = now() where id = :id")
            .param("user", assigneeId).param("id", id).update()
    }

    /** Атомарно забирает свободную заявку ручного рассмотрения; повторный конкурентный захват проигрывает. */
    fun claimManualReview(id: UUID, assigneeId: UUID): Boolean = jdbc.sql(
        "update applications set assignee_id = :user, updated_at = now() where id = :id and status = 'MANUAL_REVIEW' and (assignee_id is null or assignee_id = :user)",
    ).param("user", assigneeId).param("id", id).update() == 1

    /** Сохранение черновика с оптимистичной блокировкой. false — версия устарела. */
    fun updateDraft(id: UUID, expectedVersion: Long, c: DraftChanges): Boolean = jdbc.sql(
        """
        update applications set product_id = :product, amount = :amount, term_months = :term, purpose = :purpose,
               purpose_description = :description, form = cast(:form as jsonb), bki_consent_at = :consent,
               version = version + 1, updated_at = now()
        where id = :id and version = :version
        """,
    )
        .param("id", id).param("version", expectedVersion).param("product", c.productId).param("amount", c.amount)
        .param("term", c.termMonths).param("purpose", c.purpose?.name).param("description", c.purposeDescription)
        .param("form", c.form).param("consent", c.bkiConsentAt)
        .update() == 1

    /** Смена статуса с оптимистичной блокировкой. false — заявку успели изменить. */
    fun updateStatus(id: UUID, expectedVersion: Long, status: ApplicationStatus): Boolean = jdbc.sql(
        """
        update applications set status = :status, version = version + 1, updated_at = now(),
               submitted_at = case when :status = 'SUBMITTED' then now() else submitted_at end,
               decided_at = case when :status in ('APPROVED', 'COUNTER_OFFER', 'REJECTED') then now() else decided_at end
        where id = :id and version = :version
        """,
    ).param("id", id).param("version", expectedVersion).param("status", status.name).update() == 1
}

data class ApplicationEvent(
    val id: Long,
    val applicationId: UUID,
    val companyId: UUID,
    val type: String,
    val fromStatus: ApplicationStatus?,
    val toStatus: ApplicationStatus?,
    val actorType: ActorType,
    val actorId: UUID?,
    val actorName: String?,
    val payload: String,
    val createdAt: OffsetDateTime,
)

/** Журнал событий заявки: только добавление (запрет изменений — триггер в БД). */
@Repository
class EventRepository(private val jdbc: JdbcClient, private val json: Jsonb, private val tx: org.springframework.transaction.support.TransactionTemplate) {
    private val mapper = RowMapper { rs, _ ->
        ApplicationEvent(
            id = rs.getLong("id"),
            applicationId = rs.getObject("application_id", UUID::class.java),
            companyId = rs.getObject("company_id", UUID::class.java),
            type = rs.getString("type"),
            fromStatus = rs.getString("from_status")?.let(ApplicationStatus::valueOf),
            toStatus = rs.getString("to_status")?.let(ApplicationStatus::valueOf),
            actorType = ActorType.valueOf(rs.getString("actor_type")),
            actorId = rs.getObject("actor_id", UUID::class.java),
            actorName = rs.getString("actor_name"),
            payload = rs.getString("payload"),
            createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
        )
    }

    fun append(
        app: Application,
        type: String,
        actorType: ActorType,
        actorId: UUID?,
        actorName: String?,
        from: ApplicationStatus? = null,
        to: ApplicationStatus? = null,
        payload: Map<String, Any?> = emptyMap(),
    ): Long = tx.execute {
        // Reserve this application's row before the global commit-order lock, including for
        // callers that append an event before changing the application's state.
        jdbc.sql("select id from applications where id = :id for no key update")
            .param("id", app.id).query(UUID::class.java).single()
        jdbc.sql("select pg_advisory_xact_lock(87120931)").query { _, _ -> Unit }.list()
        jdbc.sql(
        """
        insert into application_events (application_id, company_id, type, from_status, to_status, actor_type, actor_id,
                                        actor_name, payload)
        values (:app, :company, :type, :from, :to, :actorType, :actorId, :actorName, cast(:payload as jsonb))
        returning id
        """,
    )
        .param("app", app.id).param("company", app.companyId).param("type", type).param("from", from?.name)
        .param("to", to?.name).param("actorType", actorType.name).param("actorId", actorId).param("actorName", actorName)
        .param("payload", json.write(payload))
        .query(Long::class.java).single()
        .also { id ->
            // Доставляется подписчикам только после коммита транзакции — так устроен NOTIFY в PostgreSQL
            jdbc.sql("select pg_notify('application_events', :id)").param("id", id.toString()).query { _, _ -> Unit }.list()
        }

    }!!

    fun latestId(): Long = jdbc.sql("select coalesce(max(id),0) from application_events").query(Long::class.java).single()

    fun findById(id: Long): ApplicationEvent? =
        jdbc.sql("select * from application_events where id = :id").param("id", id).query(mapper).optional().orElse(null)

    // Подача и её событие фиксируются вместе. Даже после подачи ранние события черновика
    // остаются за пределами банковского потока при восстановлении соединения.
    private val visibleInBankStream = """
        exists (select 1 from application_events submitted
                where submitted.application_id = e.application_id
                  and submitted.to_status = 'SUBMITTED' and submitted.id <= e.id)
    """

    fun listSince(lastId: Long, companyId: UUID?, limit: Int): List<ApplicationEvent> {
        val visibility = if (companyId == null) visibleInBankStream else "e.company_id = :company"
        val query = jdbc.sql("select e.* from application_events e where e.id > :last and $visibility order by e.id limit :limit")
            .param("last", lastId).param("limit", limit)
        return (if (companyId == null) query else query.param("company", companyId)).query(mapper).list()
    }

    fun listByApplication(applicationId: UUID): List<ApplicationEvent> =
        jdbc.sql("select * from application_events where application_id = :app order by id")
            .param("app", applicationId).query(mapper).list()
}
