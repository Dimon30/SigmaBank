package ru.smartcredit.mocks.sources

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import java.math.BigDecimal

@RestController
@Tag(name = "sources", description = "ФНС «Прозрачный бизнес», ГИР БО, БКИ, АБС")
class TurnoverController(private val profiles: SourceProfiles, private val simulation: Simulation) {
    @GetMapping("/abs/v1/clients/{inn}/turnover")
    @Operation(summary = "АБС банка: средние обороты по расчётному счёту за 12 месяцев (внутренний источник)")
    fun turnover(@PathVariable inn: String): TurnoverResponse {
        val p = profiles.load(inn)
        simulation.before(Source.ABS, inn)
        val credit = p.monthlyTurnover
        return TurnoverResponse(inn, credit != null, if (credit != null) 12 else 0, credit,
            credit?.multiply(BigDecimal("0.93"))?.setScale(0, java.math.RoundingMode.HALF_UP))
    }

}
