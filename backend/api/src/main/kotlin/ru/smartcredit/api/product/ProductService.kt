package ru.smartcredit.api.product

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Period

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
)

data class CalculationRequest(
    @field:NotNull @field:DecimalMin("1") val amount: BigDecimal,
    @field:NotNull @field:Min(1) @field:Max(120) val termMonths: Int,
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
    @field:NotNull @field:DecimalMin("1") val amount: BigDecimal,
    @field:NotNull @field:Min(1) @field:Max(120) val termMonths: Int,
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
