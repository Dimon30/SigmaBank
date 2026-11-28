package ru.smartcredit.api.checkout

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Repository
internal class OrderRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val select = """select o.*, f.expires_at from sales_orders o join sales_referrals f on f.id = o.referral_id"""
    private val mapOrder = RowMapper { rs, _ ->
        PurchaseOrder(rs.getObject("referral_id", UUID::class.java), "СЗ-" + rs.getLong("number").toString().padStart(6, '0'),
            rs.getString("merchant_name"), OrderSource.valueOf(rs.getString("source")),
            json.readList(rs.getString("items"), OrderLine::class.java), rs.getBigDecimal("total_rub"),
            rs.getObject("expires_at", OffsetDateTime::class.java),
            if (rs.getObject("paid_at") == null) PaymentStatus.AWAITING_PAYMENT else PaymentStatus.PAID)
    }

    fun save(id: UUID, source: OrderSource, merchant: String, lines: List<OrderLine>) {
        val total = lines.sumOf { it.unitPriceRub * it.quantity.toBigDecimal() }
        jdbc.sql("""insert into sales_orders(referral_id, source, merchant_name, items, total_rub)
            values (:id, :source, :merchant, cast(:items as jsonb), :total)
            on conflict (referral_id) do nothing""")
            .param("id", id).param("source", source.name).param("merchant", merchant)
            .param("items", json.write(lines)).param("total", total).update()
    }

    fun byReferral(id: UUID, lock: Boolean = false): PurchaseOrder? {
        val suffix = if (lock) " for update of o" else ""
        return jdbc.sql("$select where o.referral_id = :id$suffix").param("id", id).query(mapOrder).optional().orElse(null)
    }

    fun agentOrders(agent: UUID): List<PurchaseOrder> = jdbc.sql("$select where f.agent_id = :agent order by o.number desc")
        .param("agent", agent).query(mapOrder).list()

    fun byTokenHash(hash: ByteArray): PurchaseOrder {
        return jdbc.sql("""$select join users u on u.id = f.agent_id
            where f.token_hash = :hash and f.expires_at > clock_timestamp() and u.role = 'SALES_AGENT'""")
            .param("hash", hash).query(mapOrder).optional().orElseThrow { missing() }
    }

    fun byApplication(application: UUID, client: UUID, company: UUID): ApplicationOrder {
        // A direct loan legitimately has no order; other applicants' loans and unknown ids are indistinguishable.
        val owned = jdbc.sql("""select exists(select 1 from applications where id = :app and applicant_id = :client and company_id = :company)""")
            .param("app", application).param("client", client).param("company", company).query(Boolean::class.java).single()
        if (!owned) throw NotFoundException("Заявка не найдена")
        return jdbc.sql("$select where f.application_id = :app and f.accepted_by = :client")
            .param("app", application).param("client", client)
            .query { rs, n -> ApplicationOrder(mapOrder.mapRow(rs, n), rs.getBigDecimal("own_funds_rub")) }
            .optional().orElse(ApplicationOrder(null, null))
    }

    fun ownedTokenSeed(agent: UUID, id: UUID): ByteArray {
        return jdbc.sql("""select f.token_seed from sales_orders o join sales_referrals f on o.referral_id = f.id
            where f.agent_id = :agent and f.id = :id and o.paid_at is null and f.expires_at > clock_timestamp()""")
            .param("agent", agent).param("id", id).query(ByteArray::class.java).optional().orElseThrow { missing() }
    }

    fun confirmPayment(agent: UUID, id: UUID) {
        val count = jdbc.sql("""update sales_orders o set paid_at = coalesce(o.paid_at, clock_timestamp()) from sales_referrals f
            where o.referral_id = f.id and f.agent_id = :agent and f.id = :id""")
            .param("agent", agent).param("id", id).update()
        if (count == 0) missing()
    }

    fun recordOwnFunds(id: UUID, ownFunds: BigDecimal) {
        jdbc.sql("update sales_orders set own_funds_rub = :funds where referral_id = :id")
            .param("id", id).param("funds", ownFunds).update()
    }

    private fun missing(): Nothing = throw NotFoundException("Заказ недоступен")
}
