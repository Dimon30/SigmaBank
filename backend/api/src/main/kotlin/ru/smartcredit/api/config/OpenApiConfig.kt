package ru.smartcredit.api.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(@Value("\${app.version:dev}") version: String): OpenAPI = OpenAPI().info(
        Info()
            .title("Умный кредитный кабинет — API")
            .version(version)
            .description(
                "Сервер кредитного конвейера для малого и микробизнеса: кабинет клиента, " +
                    "обработка заявки банком, скоринг и кредитное решение.",
            ),
    )
}
