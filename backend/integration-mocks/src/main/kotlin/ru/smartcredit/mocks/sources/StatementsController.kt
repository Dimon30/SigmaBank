package ru.smartcredit.mocks.sources

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.mocks.common.MockError

@RestController
@Tag(name = "sources", description = "ФНС «Прозрачный бизнес», ГИР БО, БКИ, АБС")
class StatementsController(private val profiles: SourceProfiles, private val simulation: Simulation) {
    @GetMapping("/girbo/v1/statements")
    @Operation(summary = "ГИР БО: бухгалтерская отчётность за прошлый год (у ИП отчётности нет — 404)")
    fun statements(@RequestParam inn: String): ResponseEntity<Any> {
        val p = profiles.load(inn)
        simulation.before(Source.GIRBO, inn)
        val f = p.financials
        if (p.extract.kind == EntityKind.IP || f == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(MockError("NOT_FOUND", "В ГИР БО нет отчётности: индивидуальные предприниматели её не сдают"))
        }
        return ResponseEntity.ok(
            StatementsResponse(
                inn = inn, year = f.year,
                balance = mapOf("1300" to f.equity, "1410" to f.longTermBorrowings, "1510" to f.shortTermBorrowings,
                    "1520" to f.payables, "1600" to f.totalAssets),
                financialResults = mapOf("2110" to f.revenue, "2120" to f.costOfSales,
                    "2200" to f.revenue - f.costOfSales, "2330" to f.interestPayable, "2400" to f.netProfit),
            ),
        )
    }

}
