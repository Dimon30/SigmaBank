package ru.smartcredit.api.backoffice.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.backoffice.query.DashboardService

@RestController
@RequestMapping("/api/v1/bank/dashboard")
@Tag(name = "bank", description = "Рабочее место сотрудника банка")
class DashboardController(private val service: DashboardService) {

    @GetMapping
    @Operation(summary = "Воронка, доля автоматических решений, время до решения, SLA, продукты, источники и причины — за период")
    fun dashboard(@RequestParam(defaultValue = "30") days: Int) = service.dashboard(days)
}
