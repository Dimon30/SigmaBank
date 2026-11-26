package ru.smartcredit.mocks.sources

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import ru.smartcredit.mocks.common.FaultMode
import ru.smartcredit.mocks.common.SourceBadRequestException
import ru.smartcredit.mocks.registry.SourceBehavior

@RestController
@Tag(name = "sources", description = "ФНС «Прозрачный бизнес», ГИР БО, БКИ, АБС")
class CreditHistoryController(private val profiles: SourceProfiles, private val simulation: Simulation) {
    @PostMapping("/bki/v1/reports")
    @Operation(summary = "БКИ: кредитный отчёт. Без даты согласия субъекта запрос не принимается (218-ФЗ)")
    fun bki(@RequestBody request: BkiRequest): BkiReport {
        val p = profiles.load(request.inn)
        if (request.consentDate == null) throw SourceBadRequestException("CONSENT_REQUIRED", "Нет согласия субъекта на получение кредитного отчёта")
        val forced = when (p.bkiBehavior) {
            SourceBehavior.TIMEOUT -> FaultMode.TIMEOUT
            SourceBehavior.ERROR -> FaultMode.ERROR
            SourceBehavior.NORMAL -> FaultMode.NONE
        }
        simulation.before(Source.BKI, request.inn, forced)
        return CreditHistoryReport.build(request, p)
    }

}
