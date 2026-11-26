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
class ProductCalculator {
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

}
