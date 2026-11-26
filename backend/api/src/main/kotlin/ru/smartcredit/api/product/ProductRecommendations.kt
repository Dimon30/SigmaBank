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

@Service
class ProductBusinessAge(private val companies: CompanyRepository) {
    fun read(current: CurrentUser?): Int? {
        return current?.takeIf { it.role == Role.CLIENT }?.companyId
            ?.let { companies.findById(it)?.registeredAt }
            ?.let { Period.between(it, LocalDate.now()).toTotalMonths().toInt() }
    }
}

@Service
class ProductRecommendations(private val products: ProductRepository, private val age: ProductBusinessAge, private val evaluator: ProductFit) {
    /** Подбор продуктов под задачу клиента: правила прозрачные, каждое решение объяснено. */
    fun recommend(request: RecommendationRequest, current: CurrentUser?): RecommendationResponse {
        val businessAge = age.read(current)

        val items = products.findActive()
            .filter { request.purpose in it.purposes }
            .map { evaluator.evaluate(it, request, businessAge) }
            .sortedWith(compareByDescending<Recommendation> { it.available }.thenByDescending { it.fit }.thenBy { it.monthlyPayment })

        return RecommendedProductsResponse.build(request, items)
    }

}

@Service
class ProductFit(private val calculator: ProductCalculator) {
    fun evaluate(p: Product, r: RecommendationRequest, businessAgeMonths: Int?): Recommendation {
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

        val calc = calculator.calculate(p, amount, term)
        return Recommendation(
            product = ProductViews.view(p),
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

    private fun rub(value: BigDecimal) = "%,d ₽".format(value.setScale(0, RoundingMode.HALF_UP).toLong()).replace(',', ' ')
}

internal object RecommendedProductsResponse {
    fun build(request: RecommendationRequest, items: List<Recommendation>): RecommendationResponse {
        val best = items.firstOrNull { it.available }
        return RecommendationResponse(
            PurposeView(request.purpose, request.purpose.title, request.purpose.hint),
            items.map { if (it === best) it.copy(recommended = true) else it },
        )
    }
}
