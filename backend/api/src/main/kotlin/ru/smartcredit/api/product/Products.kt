package ru.smartcredit.api.product

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import java.math.BigDecimal
import java.util.UUID

/** Задача бизнеса, под которую подбирается кредит. */
enum class Purpose(val title: String, val hint: String) {
    WORKING_CAPITAL("Пополнить оборотные средства", "Закупка товаров и сырья, зарплаты, налоги"),
    EQUIPMENT("Купить оборудование или транспорт", "Станки, техника, автомобили для бизнеса"),
    EXPANSION("Расширить бизнес", "Новая точка, направление, ремонт помещения"),
    CASH_GAP("Покрыть кассовый разрыв", "Покупатели платят позже, а платить нужно сейчас"),
    CONTRACT("Исполнить контракт или тендер", "Госзаказ или крупный договор до получения оплаты"),
    OTHER("Другое", "Опишите, на что бизнесу нужны деньги"),
}

enum class Collateral(val title: String) {
    NONE("Без залога"),
    OPTIONAL("Залог по желанию — снижает ставку"),
    REQUIRED("Нужен залог"),
}

enum class Repayment(val title: String) {
    ANNUITY("Равные ежемесячные платежи"),
    INTEREST_ONLY("Проценты только за использованную сумму"),
}

data class Product(
    val id: UUID,
    val code: String,
    val name: String,
    val tagline: String,
    val description: String,
    val purposes: List<Purpose>,
    val minAmount: BigDecimal,
    val maxAmount: BigDecimal,
    val minTermMonths: Int,
    val maxTermMonths: Int,
    val baseRate: BigDecimal,
    val collateral: Collateral,
    val guaranteeRequired: Boolean,
    val minBusinessAgeMonths: Int,
    val autoDecisionLimit: BigDecimal,
    val repayment: Repayment,
    /** Сумма, начиная с которой нужны документы; 0 — документы нужны всегда (если они есть в списке). */
    val documentsThreshold: BigDecimal,
    val requiredDocuments: List<String>,
    val advantages: List<String>,
    val sortOrder: Int,
) {
    fun documentsNeeded(amount: BigDecimal): List<String> =
        if (requiredDocuments.isEmpty() || (documentsThreshold > BigDecimal.ZERO && amount <= documentsThreshold)) {
            emptyList()
        } else {
            requiredDocuments
        }
}

@Repository
class ProductRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val mapper = RowMapper { rs, _ ->
        Product(
            id = rs.getObject("id", UUID::class.java),
            code = rs.getString("code"),
            name = rs.getString("name"),
            tagline = rs.getString("tagline"),
            description = rs.getString("description"),
            purposes = (json.readList(rs.getString("purposes"), String::class.java).map(Purpose::valueOf) + Purpose.OTHER).distinct(),
            minAmount = rs.getBigDecimal("min_amount"),
            maxAmount = rs.getBigDecimal("max_amount"),
            minTermMonths = rs.getInt("min_term_months"),
            maxTermMonths = rs.getInt("max_term_months"),
            baseRate = rs.getBigDecimal("base_rate"),
            collateral = Collateral.valueOf(rs.getString("collateral")),
            guaranteeRequired = rs.getBoolean("guarantee_required"),
            minBusinessAgeMonths = rs.getInt("min_business_age_months"),
            autoDecisionLimit = rs.getBigDecimal("auto_decision_limit"),
            repayment = Repayment.valueOf(rs.getString("repayment")),
            documentsThreshold = rs.getBigDecimal("documents_threshold"),
            requiredDocuments = json.readList(rs.getString("required_documents"), String::class.java),
            advantages = json.readList(rs.getString("advantages"), String::class.java),
            sortOrder = rs.getInt("sort_order"),
        )
    }

    fun findActive(): List<Product> =
        jdbc.sql("select * from products where active order by sort_order").query(mapper).list()

    fun findByCode(code: String): Product? =
        jdbc.sql("select * from products where code = :code and active").param("code", code)
            .query(mapper).optional().orElse(null)

    fun findById(id: UUID): Product? =
        jdbc.sql("select * from products where id = :id").param("id", id).query(mapper).optional().orElse(null)
}
