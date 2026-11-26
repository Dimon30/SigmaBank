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

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "products")
class ProductRecommendationController(private val service: ProductRecommendations) {
    @PostMapping("/recommendations")
    @Operation(summary = "Подбор продуктов под задачу (с токеном клиента учитывается возраст бизнеса)", security = [])
    fun recommend(@Valid @RequestBody request: RecommendationRequest, @AuthenticationPrincipal jwt: Jwt?) =
        service.recommend(request, jwt?.let(CurrentUser::from))

}

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "products")
class ProductPurposeController {
    @GetMapping("/purposes")
    @Operation(summary = "Цели кредита для подбора", security = [])
    fun purposes() = Purpose.entries.map { PurposeView(it, it.title, it.hint) }

}
