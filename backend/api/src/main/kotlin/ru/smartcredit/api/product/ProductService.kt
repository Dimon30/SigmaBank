package ru.smartcredit.api.product

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal

data class PurposeView(val code: Purpose, val title: String, val hint: String)

data class ProductView(
    val code: String,
    val name: String,
    val tagline: String,
    val description: String,
    val purposes: List<PurposeView>,
    val minAmount: BigDecimal,
    val maxAmount: BigDecimal,
    val minTermMonths: Int,
    val maxTermMonths: Int,
    val rateFrom: BigDecimal,
    val collateral: Collateral,
    val collateralTitle: String,
    val guaranteeRequired: Boolean,
    val minBusinessAgeMonths: Int,
    val repayment: Repayment,
    val repaymentTitle: String,
    val requiredDocuments: List<String>,
    val advantages: List<String>,
    val termOptions: List<Int> = emptyList(),
)

data class CalculationRequest(
    @field:NotNull @field:DecimalMin("1") @field:DecimalMax(CreditInputPolicy.MAX_AMOUNT) val amount: BigDecimal,
    @field:NotNull @field:Min(1) @field:Max(CreditInputPolicy.MAX_TERM_MONTHS.toLong()) val termMonths: Int,
)

data class CalculationResult(
    val productCode: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val repayment: Repayment,
    val monthlyPayment: BigDecimal,
    val totalPayment: BigDecimal,
    val overpayment: BigDecimal,
    val note: String,
    val schedule: List<ScheduleRow>,
)

data class RecommendationRequest(
    @field:NotNull val purpose: Purpose,
    @field:NotNull @field:DecimalMin("1") @field:DecimalMax(CreditInputPolicy.MAX_AMOUNT) val amount: BigDecimal,
    @field:NotNull @field:Min(1) @field:Max(CreditInputPolicy.MAX_TERM_MONTHS.toLong()) val termMonths: Int,
)

data class Recommendation(
    val product: ProductView,
    val recommended: Boolean,
    val available: Boolean,
    val unavailableReason: String?,
    val fit: Int,
    val amount: BigDecimal,
    val termMonths: Int,
    val monthlyPayment: BigDecimal,
    val overpayment: BigDecimal,
    /** Почему подходит — простым языком. */
    val reasons: List<String>,
    /** Что учесть: залог, поручительство, документы, изменённые сумма или срок. */
    val warnings: List<String>,
)

data class RecommendationResponse(val purpose: PurposeView, val items: List<Recommendation>)

@Service
class ProductService(private val products: ProductRepository, private val calculator: ProductCalculator) {
    fun list() = products.findActive().map(::view)

    fun get(code: String) = view(find(code))

    fun find(code: String) = products.findByCode(code) ?: throw NotFoundException("Продукт $code не найден")

    fun calculate(code: String, amount: BigDecimal, termMonths: Int): CalculationResult =
        calculator.calculate(find(code), amount, termMonths)

    fun view(p: Product) = ProductViews.view(p)
}
