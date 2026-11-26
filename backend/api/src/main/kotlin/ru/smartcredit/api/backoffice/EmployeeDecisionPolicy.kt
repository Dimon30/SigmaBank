package ru.smartcredit.api.backoffice

import org.springframework.http.HttpStatus
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.Product
import java.math.BigDecimal
import java.math.RoundingMode

/** Условия предложения сотрудника: правила продукта и полномочий без чтения или записи данных. */
object EmployeeDecisionPolicy {
    val ANALYST_LIMIT: BigDecimal = BigDecimal(30_000_000)

    fun offer(
        product: Product,
        amount: BigDecimal,
        termMonths: Int,
        requestedRate: BigDecimal?,
        grade: Grade?,
        role: Role,
    ): OfferTerms {
        val rate = requestedRate ?: product.baseRate.add(grade?.ratePremium ?: BigDecimal.ZERO)
        checkTerms(product, amount, termMonths, rate)
        if (role != Role.HEAD && amount > ANALYST_LIMIT) {
            throw ApiException(HttpStatus.FORBIDDEN, "ABOVE_ANALYST_LIMIT",
                "Сумма выше лимита аналитика ${MoneyFormat.rub(ANALYST_LIMIT)} — нужно решение руководителя")
        }
        return OfferTerms(product.code, amount, termMonths, rate.setScale(2, RoundingMode.HALF_UP),
            LoanMath.annuityPayment(amount, rate, termMonths))
    }

    private fun checkTerms(product: Product, amount: BigDecimal, termMonths: Int, rate: BigDecimal) {
        val problems = buildList {
            if (amount < product.minAmount || amount > product.maxAmount) add("Сумма вне лимитов продукта: ${MoneyFormat.rub(product.minAmount)} — ${MoneyFormat.rub(product.maxAmount)}")
            if (termMonths < product.minTermMonths || termMonths > product.maxTermMonths) add("Срок вне лимитов продукта: ${product.minTermMonths}–${product.maxTermMonths} мес.")
            if (rate < product.baseRate) add("Ставка не может быть ниже базовой ставки продукта ${product.baseRate}%")
        }
        if (problems.isNotEmpty()) throw UnprocessableException("BAD_TERMS", problems.joinToString("; "))
    }

}
