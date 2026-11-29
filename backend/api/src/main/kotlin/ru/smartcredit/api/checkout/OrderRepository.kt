package ru.smartcredit.api.checkout

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Repository
internal class OrderRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val from = "from sales_orders o join sales_referrals f on f.id = o.referral_id"
    private val identity = "o.referral_id,o.number,o.merchant_name,o.source,o.paid_at,f.expires_at"
    private val select = "select $identity,(f.token_seed is not null) as has_invitation,o.items,o.total_rub,o.own_funds_rub,0 as composition_version $from"
    private val agreed = """select $identity,(f.token_seed is not null and s.id is null) as has_invitation,coalesce(s.items,o.items) as items,coalesce(s.total_rub,o.total_rub) as total_rub,
        coalesce(s.own_funds_rub,o.own_funds_rub) as own_funds_rub,coalesce(s.id,0) as composition_version $from
        left join lateral (select * from purchase_option_selections where order_id = o.referral_id order by id desc limit 1) s on true"""
    private val mapOrder = RowMapper { rs, _ ->
        PurchaseOrder(rs.getObject("referral_id", UUID::class.java), purchaseOrderNumber(rs.getLong("number")),
            rs.getString("merchant_name"), OrderSource.valueOf(rs.getString("source")),
            json.readList(rs.getString("items"), OrderLine::class.java), rs.getBigDecimal("total_rub"),
            rs.getObject("expires_at", OffsetDateTime::class.java),
            if (rs.getObject("paid_at") == null) PaymentStatus.AWAITING_PAYMENT else PaymentStatus.PAID,
            rs.getBoolean("has_invitation"), rs.getLong("composition_version"))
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

    fun agreedOrder(id: UUID): PurchaseOrder? = jdbc.sql("$agreed where o.referral_id = :id")
        .param("id", id).query(mapOrder).optional().orElse(null)

    fun agentOrders(agent: UUID): List<PurchaseOrder> = jdbc.sql("$agreed where f.agent_id = :agent order by o.number desc")
        .param("agent", agent).query(mapOrder).list()

    fun byTokenHash(hash: ByteArray): PurchaseOrder {
        return jdbc.sql("""$select join users u on u.id = f.agent_id
            where f.token_hash = :hash and f.expires_at > clock_timestamp() and u.role = 'SALES_AGENT'
              and not exists (select 1 from purchase_option_selections where order_id = o.referral_id)""")
            .param("hash", hash).query(mapOrder).optional().orElseThrow { missing() }
    }

    fun byApplication(application: UUID, client: UUID, company: UUID): ApplicationOrder {
        // A direct loan legitimately has no order; other applicants' loans and unknown ids are indistinguishable.
        val owned = jdbc.sql("""select exists(select 1 from applications where id = :app and applicant_id = :client and company_id = :company)""")
            .param("app", application).param("client", client).param("company", company).query(Boolean::class.java).single()
        if (!owned) throw NotFoundException("Заявка не найдена")
        return jdbc.sql("$agreed where f.application_id = :app and f.accepted_by = :client")
            .param("app", application).param("client", client)
            .query { rs, n -> ApplicationOrder(mapOrder.mapRow(rs, n), rs.getBigDecimal("own_funds_rub")) }
            .optional().orElse(ApplicationOrder(null, null))
    }

    fun ownedTokenSeed(agent: UUID, id: UUID): ByteArray {
        return jdbc.sql("""select f.token_seed from sales_orders o join sales_referrals f on o.referral_id = f.id
            where f.agent_id = :agent and f.id = :id and f.token_seed is not null and o.paid_at is null and f.expires_at > clock_timestamp()
              and not exists (select 1 from purchase_option_selections where order_id = o.referral_id)""")
            .param("agent", agent).param("id", id).query(ByteArray::class.java).optional().orElseThrow { missing() }
    }

    fun confirmPayment(agent: UUID, id: UUID, expectedVersion: Long?) {
        jdbc.sql("select o.referral_id $from where f.agent_id=:agent and o.referral_id=:id for update of o")
            .param("agent", agent).param("id", id).query(UUID::class.java).optional().orElseThrow { missing() }
        val current = agreedOrder(id) ?: missing()
        if (current.paymentStatus == PaymentStatus.PAID) return
        if (current.compositionVersion != (expectedVersion ?: 0L)) {
            throw ConflictException("ORDER_CHANGED", "Состав заказа изменился. Сверьте новую сумму оплаты.")
        }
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
