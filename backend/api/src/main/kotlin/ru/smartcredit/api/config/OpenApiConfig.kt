package ru.smartcredit.api.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(props: AppProperties): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Умный кредитный кабинет — API")
                .version(props.version)
                .description(
                    "Сервер кредитного конвейера для малого и микробизнеса: кабинет клиента, " +
                        "обработка заявки банком, скоринг и кредитное решение. " +
                        "Авторизация: POST /api/v1/auth/login → Bearer-токен.",
                ),
        )
        .components(
            Components().addSecuritySchemes(
                BEARER,
                SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
            ),
        )
        .addSecurityItem(SecurityRequirement().addList(BEARER))

    companion object {
        const val BEARER = "bearer"
    }
}
