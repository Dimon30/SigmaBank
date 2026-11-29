package ru.smartcredit.api.inperson

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.checkout.OrderLine
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.salesagent.DirectReferralTerms
import ru.smartcredit.api.salesagent.ReferralProgram
import java.time.OffsetDateTime
import java.util.UUID

@Repository
internal class InPersonDraftRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val selectDraft = """select d.*, u.full_name as agent_name, f.application_id, f.accepted_by
        from in_person_drafts d join users u on u.id = d.agent_id
        left join sales_referrals f on f.id = d.id"""
    private val order = "order by d.created_at desc, d.id"
    private val mapper = RowMapper { rs, _ ->
        val application = rs.getObject("application_id", UUID::class.java)
        val status = when {
            application != null -> InPersonDraftStatus.ACCEPTED
            rs.getObject("declined_at") != null -> InPersonDraftStatus.DECLINED
            else -> InPersonDraftStatus.PENDING
        }
        val view = InPersonDraftView(
            rs.getObject("id", UUID::class.java), rs.getString("inn"), rs.getString("agent_name"),
            rs.getString("product_code"), Purpose.valueOf(rs.getString("purpose")), rs.getBigDecimal("amount"),
            rs.getInt("term_months"), rs.getString("description"),
            rs.getObject("created_at", OffsetDateTime::class.java), status,
            rs.getString("order_item")?.let { InPersonPurchaseOrder(it, rs.getBigDecimal("order_price"), rs.getBigDecimal("own_contribution"),
                json.readList(rs.getString("order_lines"), OrderLine::class.java)) },
        )
        InPersonDraftRecord(view, rs.getObject("agent_id", UUID::class.java), DirectReferralTerms(
            ReferralProgram.valueOf(rs.getString("program")), rs.getBigDecimal("reward_rate_percent"),
            rs.getBigDecimal("reward_cap_rub")), application, rs.getObject("accepted_by", UUID::class.java),
            rs.getObject("passport_checked_at") != null)
    }

    fun insert(agent: UUID, key: UUID, r: InPersonDraftRequest, terms: DirectReferralTerms): InPersonDraftRecord {
        jdbc.sql("""insert into in_person_drafts(id, agent_id, request_key, inn, product_code, purpose,
                amount, term_months, description, program, reward_rate_percent, reward_cap_rub,
                order_item, order_price, own_contribution, order_lines, passport_checked_at)
            values (:id, :agent, :key, :inn, :product, :purpose, :amount, :term, :description, :program, :rate, :cap,
                :item, :price, :contribution, cast(:lines as jsonb), case when :checked then now() end)
            on conflict(agent_id, request_key) do nothing""")
            .param("id", UUID.randomUUID()).param("agent", agent).param("key", key).param("inn", r.inn)
            .param("product", r.productCode).param("purpose", r.purpose.name).param("amount", r.amount)
            .param("term", r.termMonths).param("description", r.description).param("program", terms.program.name)
            .param("rate", terms.rate).param("cap", terms.cap).param("checked", r.passportChecked)
            .param("item", r.purchaseOrder?.item).param("price", r.purchaseOrder?.price)
            .param("contribution", r.purchaseOrder?.ownContribution).param("lines", json.write(r.purchaseOrder?.items.orEmpty())).update()
        return checkNotNull(byRequest(agent, key))
    }

    fun byRequest(agent: UUID, key: UUID): InPersonDraftRecord? =
        jdbc.sql("$selectDraft where d.agent_id = :agent and d.request_key = :key")
            .param("agent", agent).param("key", key).query(mapper).optional().orElse(null)

    fun byAgent(agent: UUID): List<InPersonDraftView> =
        jdbc.sql("$selectDraft where d.agent_id = :agent $order").param("agent", agent)
            .query(mapper).list().map { it.view }

    fun pending(inn: String): List<InPersonDraftView> = jdbc.sql("""$selectDraft where d.inn = :inn
        and d.declined_at is null and f.id is null and u.role = 'SALES_AGENT' $order""")
        .param("inn", inn).query(mapper).list().map { it.view }

    fun lock(inn: String, id: UUID): InPersonDraftRecord {
        jdbc.sql("select id from in_person_drafts where inn = :inn and id = :id for update")
            .param("inn", inn).param("id", id).query(UUID::class.java).optional().orElseThrow(::missing)
        // Отдельный снимок после ожидания блокировки видит принятие в конкурирующей транзакции.
        return jdbc.sql("$selectDraft where d.id = :id and u.role = 'SALES_AGENT'")
            .param("id", id).query(mapper).optional().orElseThrow(::missing)
    }

    fun decline(id: UUID, client: UUID) {
        jdbc.sql("update in_person_drafts set declined_at = now(), declined_by = :client where id = :id")
            .param("client", client).param("id", id).update()
    }

    private fun missing() = NotFoundException("Возможная заявка недоступна")
}
