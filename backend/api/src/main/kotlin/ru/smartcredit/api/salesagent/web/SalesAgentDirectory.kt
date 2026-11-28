package ru.smartcredit.api.salesagent.web

import io.swagger.v3.oas.annotations.Operation
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

data class SalesAgentDirectoryEntry(val login: String, val name: String)

@RestController
class SalesAgentDirectory(private val jdbc: JdbcClient) {
    @GetMapping("/api/v1/client/sales-agents")
    @Operation(operationId = "salesAgentDirectory", summary = "Агенты по продажам, которым клиент может поручить подготовку заявки")
    fun salesAgentDirectory(): List<SalesAgentDirectoryEntry> =
        jdbc.sql("select login, full_name from users where role = 'SALES_AGENT' order by full_name, login")
            .query { rs, _ -> SalesAgentDirectoryEntry(rs.getString("login"), rs.getString("full_name")) }
            .list()
}
