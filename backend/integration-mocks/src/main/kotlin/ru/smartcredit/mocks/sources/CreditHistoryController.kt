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
import java.time.LocalDate
import java.util.UUID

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
        val h = p.creditHistory
        val obligations = h.obligations.map {
            BkiObligation(it.kind, it.creditor, it.amount, "RUB", it.openedAt, it.termMonths, it.outstanding,
                it.monthlyPayment, it.currentOverdue, it.worstOverdueDays, if (it.closed) "CLOSED" else "ACTIVE")
        }
        val active = obligations.filter { it.status == "ACTIVE" }
        return BkiReport(
            reportId = UUID.nameUUIDFromBytes((request.inn + LocalDate.now()).toByteArray()).toString(),
            generatedAt = LocalDate.now(),
            subjectInn = request.inn,
            subjectName = p.extract.shortName ?: p.extract.fullName,
            obligations = obligations,
            summary = BkiSummary(
                activeObligations = active.size,
                totalOutstanding = active.sumOf { it.outstanding },
                monthlyPayments = active.sumOf { it.monthlyPayment },
                currentOverdue = active.sumOf { it.currentOverdue },
                worstOverdueDays24m = obligations.maxOfOrNull { it.worstOverdueDays24m } ?: 0,
            ),
            inquiries30d = h.inquiries30d,
            inquiries180d = h.inquiries180d,
            rejections180d = h.rejections180d,
        )
    }

}
