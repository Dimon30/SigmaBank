package ru.smartcredit.api.product

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal

data class CreditInputOptions(val minAmount: BigDecimal, val maxAmount: BigDecimal,
    val minTermMonths: Int, val maxTermMonths: Int, val termOptions: List<Int>)

/** Границы запроса и предлагаемые сроки общие для подбора и мастера заявки. */
object CreditInputPolicy {
    const val MAX_AMOUNT = "500000000"
    const val MAX_TERM_MONTHS = 120
    private val suggestedTerms = listOf(3, 6, 12, 18, 24, 36, 48, 60, 72, 84, 96, 108, 120)

    fun options(): CreditInputOptions = CreditInputOptions(BigDecimal.ONE, BigDecimal(MAX_AMOUNT),
        1, MAX_TERM_MONTHS, terms(1, MAX_TERM_MONTHS))

    fun terms(min: Int, max: Int): List<Int> = (suggestedTerms.filter { it in min..max } + listOf(min, max)).distinct().sorted()
}

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "products")
class CreditInputController {
    @GetMapping("/input-options")
    @Operation(summary = "Границы запроса и варианты срока кредита", security = [])
    fun options() = CreditInputPolicy.options()
}
