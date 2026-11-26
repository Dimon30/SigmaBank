package ru.smartcredit.api.feed

import org.springframework.stereotype.Component
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Открытые сведения ФНС и обороты по счёту для персонализации, пока у клиента нет заявок.
 * Кэш на 10 минут — лента не нагружает источники.
 */
@Component
class CompanyInsights(private val sources: SourceClients) {
    private data class Entry(val taxpayer: TaxpayerData?, val turnover: TurnoverData?, val at: Instant)

    private val cache = ConcurrentHashMap<String, Entry>()

    fun of(inn: String): Pair<TaxpayerData?, TurnoverData?> {
        val entry = cache[inn]?.takeIf { Duration.between(it.at, Instant.now()) < Duration.ofMinutes(10) }
            ?: Entry(
                (sources.taxpayer(inn) as? SourceResult.Ok)?.data,
                (sources.turnover(inn) as? SourceResult.Ok)?.data,
                Instant.now(),
            ).also { cache[inn] = it }
        return entry.taxpayer to entry.turnover
    }
}

