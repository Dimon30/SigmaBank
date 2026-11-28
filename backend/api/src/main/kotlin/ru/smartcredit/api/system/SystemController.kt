package ru.smartcredit.api.system

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.OffsetDateTime

data class SystemInfo(
    val service: String,
    val version: String,
    val schemaVersion: String?,
    val serverTime: OffsetDateTime,
)

@RestController
@RequestMapping("/api/v1/system")
@Tag(name = "system", description = "Служебная информация о сервисе")
class SystemController(
    private val jdbc: JdbcTemplate,
    @Value("\${app.version:dev}") private val version: String,
) {
    @GetMapping("/info")
    @Operation(summary = "Версия сервиса и схемы БД")
    fun info(): SystemInfo = SystemInfo(
        service = "smart-credit-api",
        version = version,
        schemaVersion = jdbc.queryForObject(
            """select (select version from flyway_schema_history
               where success and version is not null order by installed_rank desc limit 1)""",
            String::class.java,
        ),
        serverTime = OffsetDateTime.now(),
    )
}
