package ru.smartcredit.api.product

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser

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
