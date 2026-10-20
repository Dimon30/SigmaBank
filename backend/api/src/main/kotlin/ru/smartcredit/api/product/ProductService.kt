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
class ProductService(private val products: ProductRepository, private val companies: CompanyRepository) {

    fun purposes() = Purpose.entries.map { PurposeView(it, it.title, it.hint) }

    fun list() = products.findActive().map(::view)

    fun get(code: String) = view(find(code))

    fun find(code: String) = products.findByCode(code) ?: throw NotFoundException("Продукт $code не найден")

    fun calculate(code: String, amount: BigDecimal, termMonths: Int): CalculationResult =
        calculate(find(code), amount, termMonths)

    fun calculate(product: Product, amount: BigDecimal, termMonths: Int): CalculationResult {
        val rate = product.baseRate
        return when (product.repayment) {
            Repayment.ANNUITY -> {
                val payment = LoanMath.annuityPayment(amount, rate, termMonths)
                val schedule = LoanMath.schedule(amount, rate, termMonths, LocalDate.now())
                val total = schedule.sumOf { it.payment }
                CalculationResult(
                    product.code, amount, termMonths, rate, product.repayment, payment, total, total - amount,
                    "Расчёт по базовой ставке. Итоговая ставка зависит от оценки заявки.", schedule,
                )
            }
            Repayment.INTEREST_ONLY -> {
                val interest = LoanMath.monthlyInterest(amount, rate)
                CalculationResult(
                    product.code, amount, termMonths, rate, product.repayment, interest,
                    amount + interest.multiply(BigDecimal(termMonths)), interest.multiply(BigDecimal(termMonths)),
                    "Проценты начисляются только на использованную часть лимита. " +
                        "Показан платёж при полном использовании лимита весь месяц.",
                    emptyList(),
                )
            }
        }
    }

    /** Подбор продуктов под задачу клиента: правила прозрачные, каждое решение объяснено. */
    fun recommend(request: RecommendationRequest, current: CurrentUser?): RecommendationResponse {
        val businessAge = current?.takeIf { it.role == Role.CLIENT }?.companyId
            ?.let { companies.findById(it)?.registeredAt }
            ?.let { Period.between(it, LocalDate.now()).toTotalMonths().toInt() }

        val items = products.findActive()
            .filter { request.purpose in it.purposes }
            .map { evaluate(it, request, businessAge) }
            .sortedWith(compareByDescending<Recommendation> { it.available }.thenByDescending { it.fit }.thenBy { it.monthlyPayment })

        val best = items.firstOrNull { it.available }
        return RecommendationResponse(
            PurposeView(request.purpose, request.purpose.title, request.purpose.hint),
            items.map { if (it === best) it.copy(recommended = true) else it },
        )
    }

    private fun evaluate(p: Product, r: RecommendationRequest, businessAgeMonths: Int?): Recommendation {
        val reasons = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var fit = 60

        val amount = r.amount.coerceIn(p.minAmount, p.maxAmount)
        when {
            r.amount > p.maxAmount -> { fit -= 15; warnings += "Максимальная сумма по продукту — ${rub(p.maxAmount)}, расчёт показан для неё" }
            r.amount < p.minAmount -> { fit -= 15; warnings += "Минимальная сумма по продукту — ${rub(p.minAmount)}, расчёт показан для неё" }
            else -> { fit += 20; reasons += "Нужная сумма ${rub(r.amount)} входит в лимит продукта" }
        }

        val term = r.termMonths.coerceIn(p.minTermMonths, p.maxTermMonths)
        if (term != r.termMonths) {
            fit -= 5
            warnings += "Срок по продукту — от ${p.minTermMonths} до ${p.maxTermMonths} мес., расчёт показан на $term мес."
        } else {
            fit += 10
        }

        when (p.collateral) {
            Collateral.NONE -> { fit += 5; reasons += "Залог не нужен" }
            Collateral.OPTIONAL -> reasons += "Залог не обязателен, но снижает ставку"
            Collateral.REQUIRED -> { fit -= 5; warnings += "Нужен залог — обычно это приобретаемое имущество" }
        }
        if (p.guaranteeRequired) warnings += "Нужно поручительство собственника бизнеса"
        if (p.repayment == Repayment.INTEREST_ONLY) reasons += "Проценты — только за использованные деньги"

        val docs = p.documentsNeeded(amount)
        if (docs.isEmpty()) {
            fit += 5
            reasons += "Документы не нужны — решение по данным из реестров"
        } else {
            warnings += "Понадобятся документы: ${docs.joinToString("; ") { it.replaceFirstChar(Char::lowercase) }}"
        }
        reasons += p.advantages.filterNot { adv -> reasons.any { it.contains(adv, ignoreCase = true) } }.take(2)

        val unavailable = businessAgeMonths?.takeIf { it < p.minBusinessAgeMonths }?.let {
            "Продукт доступен бизнесу старше ${p.minBusinessAgeMonths} мес., вашему — $it мес."
        }

        val calc = calculate(p, amount, term)
        return Recommendation(
            product = view(p),
            recommended = false,
            available = unavailable == null,
            unavailableReason = unavailable,
            fit = fit.coerceIn(0, 100),
            amount = amount,
            termMonths = term,
            monthlyPayment = calc.monthlyPayment.setScale(0, RoundingMode.HALF_UP),
            overpayment = calc.overpayment.setScale(0, RoundingMode.HALF_UP),
            reasons = reasons.distinct(),
            warnings = warnings,
        )
    }

    fun view(p: Product) = ProductView(
        code = p.code,
        name = p.name,
        tagline = p.tagline,
        description = p.description,
        purposes = p.purposes.map { PurposeView(it, it.title, it.hint) },
        minAmount = p.minAmount,
        maxAmount = p.maxAmount,
        minTermMonths = p.minTermMonths,
        maxTermMonths = p.maxTermMonths,
        rateFrom = p.baseRate,
        collateral = p.collateral,
        collateralTitle = p.collateral.title,
        guaranteeRequired = p.guaranteeRequired,
        minBusinessAgeMonths = p.minBusinessAgeMonths,
        repayment = p.repayment,
        repaymentTitle = p.repayment.title,
        requiredDocuments = p.requiredDocuments,
        advantages = p.advantages,
    )

    private fun rub(value: BigDecimal) = "%,d ₽".format(value.setScale(0, RoundingMode.HALF_UP).toLong()).replace(',', ' ')
}

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "products", description = "Кредитные продукты: каталог, подбор под задачу, калькулятор")
class ProductController(private val service: ProductService) {

    @GetMapping
    @Operation(summary = "Каталог продуктов", security = [])
    fun list() = service.list()

    @GetMapping("/purposes")
    @Operation(summary = "Цели кредита для подбора", security = [])
    fun purposes() = service.purposes()

    @GetMapping("/{code}")
    @Operation(summary = "Продукт", security = [])
    fun get(@PathVariable code: String) = service.get(code)

    @PostMapping("/recommendations")
    @Operation(summary = "Подбор продуктов под задачу (с токеном клиента учитывается возраст бизнеса)", security = [])
    fun recommend(@Valid @RequestBody request: RecommendationRequest, @AuthenticationPrincipal jwt: Jwt?) =
        service.recommend(request, jwt?.let(CurrentUser::from))

    @PostMapping("/{code}/calculation")
    @Operation(summary = "Калькулятор платежа и график", security = [])
    fun calculate(@PathVariable code: String, @Valid @RequestBody request: CalculationRequest) =
        service.calculate(code, request.amount, request.termMonths)
}
