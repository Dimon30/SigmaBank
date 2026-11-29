package ru.smartcredit.api.purchaseoptions

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.checkout.OrderLine
import ru.smartcredit.api.checkout.purchaseOrderNumber
import ru.smartcredit.api.common.Jsonb
import java.math.BigDecimal
import java.util.UUID

internal data class PurchaseContext(
    val orderId: UUID, val applicantId: UUID, val applicationVersion: Long, val lines: List<OrderLine>,
    val total: BigDecimal, val planned: BigDecimal, val offerId: Long?, val principal: BigDecimal?,
    val equipmentOffer: Boolean, val eligible: Boolean, val selectionVersion: Long, val selectedId: String?,
    val latestTurn: UUID?, val agreed: PurchaseOption?, val offerTerms: String, val mode: PurchaseOptionsMode,
)

@Repository
internal class PurchaseContextRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val purchase = """from applications a join sales_referrals f on f.application_id = a.id
        join sales_orders o on o.referral_id = f.id"""
    private val scope = "a.company_id = :company and a.submitted_at is not null and o.own_funds_rub is not null"
    private val details = """$purchase
        left join lateral (select * from offers where application_id = a.id order by id desc limit 1) b on true
        left join products p on p.id = b.product_id
        left join lateral (select * from purchase_option_selections where order_id = o.referral_id
            and offer_id < b.id order by id desc limit 1) prior on true
        left join lateral (select * from purchase_option_selections where order_id = o.referral_id
            order by id desc limit 1) s on true"""
    private val partialApproval = """(a.status in ('APPROVED','COUNTER_OFFER') and o.paid_at is null and b.state = 'ACTIVE'
        and b.expires_at > clock_timestamp() and b.amount + coalesce(prior.own_funds_rub,o.own_funds_rub) < coalesce(prior.total_rub,o.total_rub))"""
    private val rejected = "a.status = 'REJECTED'"
    private val eligible = "($partialApproval or ($rejected and o.paid_at is null))"
    private val history = """exists (select 1 from purchase_option_turns t where t.application_id = a.id and t.company_id = a.company_id)"""

    fun load(id: UUID, company: UUID): PurchaseContext? = jdbc.sql("""select o.referral_id,
        coalesce(case when $rejected then s.items else prior.items end,o.items) as items,
        coalesce(case when $rejected then s.total_rub else prior.total_rub end,o.total_rub) as total_rub,
        coalesce(case when $rejected then s.own_funds_rub else prior.own_funds_rub end,o.own_funds_rub) as own_funds_rub,
        a.applicant_id, a.version, ($rejected) as self_funded, b.id as offer_id,
        b.amount, concat_ws('/',b.rate,b.term_months,b.monthly_payment,extract(epoch from b.expires_at)) as offer_terms,
        (p.code = 'INVESTMENT' and p.id = a.product_id and a.purpose = 'EQUIPMENT') as equipment_offer,
        $eligible as eligible, s.id as selection_version, case when s.offer_id = b.id then s.option_id end as option_id,
        s.option_id as agreed_id, s.items as agreed_items, s.total_rub as agreed_total, s.own_funds_rub as agreed_own,
        coalesce(agreed_base.items,o.items) as agreed_original, coalesce(agreed_base.own_funds_rub,o.own_funds_rub) as agreed_plan,
        (select t.request_id from purchase_option_turns t where t.application_id=a.id and t.company_id=a.company_id
            order by t.turn_no desc limit 1) as latest_turn $details
        left join lateral (select items,own_funds_rub from purchase_option_selections where order_id = o.referral_id
            and offer_id < s.offer_id order by id desc limit 1) agreed_base on true
        where $scope and a.id = :id""")
        .param("id", id).param("company", company).query { rs, _ ->
            PurchaseContext(rs.getObject("referral_id", UUID::class.java), rs.getObject("applicant_id", UUID::class.java),
                rs.getLong("version"), json.readList(rs.getString("items"), OrderLine::class.java),
                rs.getBigDecimal("total_rub"), rs.getBigDecimal("own_funds_rub"), rs.getObject("offer_id", java.lang.Long::class.java)?.toLong(),
                rs.getBigDecimal("amount"), rs.getBoolean("equipment_offer"), rs.getBoolean("eligible"),
                rs.getLong("selection_version"), rs.getString("option_id"), rs.getObject("latest_turn", UUID::class.java),
                rs.getString("agreed_id")?.let { selectedId ->
                    val own = rs.getBigDecimal("agreed_own")
                    val retained = json.readList(rs.getString("agreed_items"), OrderLine::class.java)
                    val original = json.readList(rs.getString("agreed_original"), OrderLine::class.java)
                    PurchaseOption(selectedId, "Согласованная комплектация", "По этому составу продавец выставляет счёт.",
                        retained, rs.getBigDecimal("agreed_total"), own, (own - rs.getBigDecimal("agreed_plan")).max(BigDecimal.ZERO),
                        PurchaseCombinations.deferredItems(original, retained))
                }, rs.getString("offer_terms"),
                if (rs.getBoolean("self_funded")) PurchaseOptionsMode.SELF_FUNDED else PurchaseOptionsMode.CREDIT_OFFER)
        }.optional().orElse(null)

    fun list(company: UUID): List<SharedPurchase> = jdbc.sql("""select a.id, o.number $details
        where $scope and ($eligible or $history or (s.id is not null and not ($rejected))) order by o.number desc""")
        .param("company", company).query { rs, _ ->
            SharedPurchase(rs.getObject("id", UUID::class.java), purchaseOrderNumber(rs.getLong("number")))
        }.list()

    /** Offer commands update the offer before changing the application status. Take locks in the same order. */
    fun lock(id: UUID, company: UUID) {
        jdbc.sql("""select b.id $purchase join offers b on b.application_id = a.id where $scope and a.id = :id
            order by b.id desc limit 1 for share of b""")
            .param("id", id).param("company", company).query(Long::class.java).optional()
        jdbc.sql("""select a.id $purchase where $scope and a.id = :id for update of a,o""")
            .param("id", id).param("company", company).query(UUID::class.java).optional()
    }

    fun replay(id: UUID, key: UUID): PurchaseSelectionRequest? = jdbc.sql("""select previous_revision, option_id
        from purchase_option_selections where application_id=:app and request_key=:key""")
        .param("app", id).param("key", key).query { rs, _ -> PurchaseSelectionRequest(rs.getString(1), rs.getString(2)) }
        .optional().orElse(null)

    fun record(app: UUID, actor: UUID, key: UUID, revision: String, ctx: PurchaseContext, item: PurchaseOption) {
        jdbc.sql("""insert into purchase_option_selections
            (application_id,order_id,offer_id,actor_id,request_key,previous_revision,option_id,items,total_rub,own_funds_rub)
            values (:app,:order,:offer,:actor,:key,:revision,:option,cast(:items as jsonb),:total,:funds)""")
            .param("app", app).param("order", ctx.orderId).param("offer", ctx.offerId).param("actor", actor)
            .param("key", key).param("revision", revision).param("option", item.id).param("items", json.write(item.items))
            .param("total", item.totalRub).param("funds", item.ownFundsRub).update()
    }
}
