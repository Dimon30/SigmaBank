package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductCalculator
import java.math.BigDecimal
import java.math.RoundingMode

@Component
class ApplicationEstimateQuery(private val calculator: ProductCalculator) {
    fun read(product: Product?, app: Application): Estimate? {
        if (product == null || app.amount == null || app.termMonths == null) return null
        if (app.amount <= BigDecimal.ZERO || app.termMonths <= 0) return null
        val calc = calculator.calculate(product, app.amount, app.termMonths)
        return Estimate(product.baseRate, calc.monthlyPayment.setScale(0, RoundingMode.HALF_UP),
            calc.overpayment.setScale(0, RoundingMode.HALF_UP), "Предварительный расчёт по базовой ставке")
    }
}
