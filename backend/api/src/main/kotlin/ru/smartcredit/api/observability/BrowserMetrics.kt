package ru.smartcredit.api.observability

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.DistributionSummary
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.common.ApiException
import java.util.concurrent.atomic.AtomicLong

data class VitalRequest(val app: String, val screen: String, val name: String, val value: Double)

@RestController
class BrowserMetrics(private val registry: MeterRegistry) {
    private val minute = AtomicLong(0)
    private val count = AtomicLong(0)

    @PostMapping("/api/v1/telemetry/vitals")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun record(@RequestBody value: VitalRequest) {
        validate(value)
        // Ограниченный общий бюджет приёма, без хранения IP пользователей.
        val now = System.currentTimeMillis() / 60_000
        if (minute.getAndSet(now) != now) count.set(0)
        if (count.incrementAndGet() > 10_000) throw ApiException(HttpStatus.TOO_MANY_REQUESTS, "TELEMETRY_LIMIT", "Лимит измерений")
        if (value.name == "ERROR") registry.counter("browser.errors", "app", value.app, "screen", value.screen).increment()
        else DistributionSummary.builder("browser.vital").tags("app", value.app, "screen", value.screen, "vital", value.name)
            .publishPercentileHistogram().maximumExpectedValue(if (value.name == "CLS") 10.0 else 60_000.0)
            .register(registry).record(value.value)
    }

    private fun validate(value: VitalRequest) {
        if (value.app !in setOf("client-web", "bank-web") ||
            value.screen !in setOf("login", "applications", "products", "home") ||
            value.name !in setOf("LCP", "INP", "CLS", "ERROR") ||
            !value.value.isFinite() || value.value < 0 || value.value > 3_600_000) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_VITAL", "Некорректные параметры измерения")
        }
    }

}
