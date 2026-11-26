package ru.smartcredit.mocks.sources

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import ru.smartcredit.fns.EntityKind
import java.math.BigDecimal

@RestController
@Tag(name = "sources", description = "ФНС «Прозрачный бизнес», ГИР БО, БКИ, АБС")
class TaxpayerController(private val profiles: SourceProfiles, private val simulation: Simulation) {
    @GetMapping("/pb/v1/taxpayer")
    @Operation(summary = "«Прозрачный бизнес»: открытые сведения о налогоплательщике за прошлый год")
    fun taxpayer(@RequestParam inn: String): TaxpayerResponse {
        val p = profiles.load(inn)
        simulation.before(Source.PB, inn)
        val t = p.taxpayer
        return TaxpayerResponse(
            inn = inn, year = 2025, averageHeadcount = t.employees, taxRegimes = listOf(t.taxRegime),
            income = t.incomeLastYear.takeIf { p.extract.kind == EntityKind.UL },
            expenses = t.expensesLastYear.takeIf { p.extract.kind == EntityKind.UL },
            taxesPaid = t.taxesPaidLastYear,
            arrears = t.arrears, taxOffencesCount = t.penalties, massAddress = t.massAddress, massHead = t.massHead,
            unreliableInfo = t.unreliableInfo, smbCategory = smbCategory(t.employees, t.incomeLastYear),
        )
    }

    /** Категория субъекта МСП по ст. 4 209-ФЗ и ПП РФ № 265 (численность и доход). */
    private fun smbCategory(employees: Int, income: BigDecimal): String? = when {
        employees <= 15 && income <= BigDecimal(120_000_000) -> "MICRO"
        employees <= 100 && income <= BigDecimal(800_000_000) -> "SMALL"
        employees <= 250 && income <= BigDecimal(2_000_000_000) -> "MEDIUM"
        else -> null
    }}
