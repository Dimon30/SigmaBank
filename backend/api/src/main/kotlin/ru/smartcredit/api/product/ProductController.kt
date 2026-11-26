package ru.smartcredit.api.product

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "products", description = "Кредитные продукты: каталог, подбор под задачу, калькулятор")
class ProductController(private val service: ProductService) {

    @GetMapping
    @Operation(summary = "Каталог продуктов", security = [])
    fun list() = service.list()

    @GetMapping("/{code}")
    @Operation(summary = "Продукт", security = [])
    fun get(@PathVariable code: String) = service.get(code)

    @PostMapping("/{code}/calculation")
    @Operation(summary = "Калькулятор платежа и график", security = [])
    fun calculate(@PathVariable code: String, @Valid @RequestBody request: CalculationRequest) =
        service.calculate(code, request.amount, request.termMonths)
}
