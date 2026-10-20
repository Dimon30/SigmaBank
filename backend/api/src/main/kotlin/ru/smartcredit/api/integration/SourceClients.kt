package ru.smartcredit.api.integration

import com.fasterxml.jackson.annotation.JsonProperty
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.ResourceAccessException
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate

/** Источники данных конвейера. */
enum class SourceCode(val title: String) {
    EGRUL("ЕГРЮЛ/ЕГРИП"),
    PB("ФНС «Прозрачный бизнес»"),
    GIRBO("ГИР БО"),
    BKI("Бюро кредитных историй"),
    ABS("Обороты по счёту в банке"),
}

/** Ответ источника: данные, «нет данных» (это тоже ответ) или недоступность. */
sealed interface SourceResult<out T> {
    data class Ok<T>(val data: T) : SourceResult<T>
    data class NotFound(val message: String) : SourceResult<Nothing>
    data class Unavailable(val message: String) : SourceResult<Nothing>
}

data class TaxpayerData(
    val inn: String,
    val year: Int,
    val averageHeadcount: Int,
    val taxRegimes: List<String>,
    val income: BigDecimal?,
    val expenses: BigDecimal?,
    val taxesPaid: BigDecimal,
    val arrears: BigDecimal,
    val taxOffencesCount: Int,
    val massAddress: Boolean,
    val massHead: Boolean,
    val unreliableInfo: Boolean,
    val smbCategory: String?,
)

data class StatementsData(
    val inn: String,
    val year: Int,
    val balance: Map<String, BigDecimal>,
    val financialResults: Map<String, BigDecimal>,
) {
    val revenue: BigDecimal? get() = financialResults["2110"]
    val netProfit: BigDecimal? get() = financialResults["2400"]
    val interestPayable: BigDecimal? get() = financialResults["2330"]
    val totalAssets: BigDecimal? get() = balance["1600"]
    val equity: BigDecimal? get() = balance["1300"]
    val borrowings: BigDecimal get() = (balance["1410"] ?: BigDecimal.ZERO) + (balance["1510"] ?: BigDecimal.ZERO)
}

data class BkiObligationData(
    val type: String,
    val creditor: String,
    val amount: BigDecimal,
    val openedAt: LocalDate,
    val termMonths: Int,
    val outstanding: BigDecimal,
    val monthlyPayment: BigDecimal,
    val currentOverdue: BigDecimal,
    val worstOverdueDays24m: Int,
    val status: String,
)

data class BkiSummaryData(
    val activeObligations: Int,
    val totalOutstanding: BigDecimal,
    val monthlyPayments: BigDecimal,
    val currentOverdue: BigDecimal,
    val worstOverdueDays24m: Int,
)

data class BkiReportData(
    val reportId: String,
    val generatedAt: LocalDate,
    val subjectInn: String,
    val subjectName: String,
    val obligations: List<BkiObligationData>,
    val summary: BkiSummaryData,
    val inquiries30d: Int,
    val inquiries180d: Int,
    val rejections180d: Int,
)

data class TurnoverData(
    val inn: String,
    @get:JsonProperty("isClient")
    val isClient: Boolean,
    val months: Int,
    val averageMonthlyCredit: BigDecimal?,
    val averageMonthlyDebit: BigDecimal?,
)

/**
 * Клиенты источников: таймауты (IntegrationHttp), circuit breaker на каждый источник,
 * единая классификация ответов. Ретраи с задержкой делает очередь задач конвейера.
 */
@Component
class SourceClients(private val http: IntegrationHttp) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val breakers = CircuitBreakerRegistry.of(
        CircuitBreakerConfig.custom()
            .slidingWindowSize(4)
            .minimumNumberOfCalls(2)
            .failureRateThreshold(50f)
            .waitDurationInOpenState(Duration.ofSeconds(20))
            .permittedNumberOfCallsInHalfOpenState(1)
            .recordExceptions(SourceUnavailableException::class.java)
            .build(),
    )

    fun breakerState(source: SourceCode): CircuitBreaker.State = breakers.circuitBreaker(source.name).state

    fun taxpayer(inn: String): SourceResult<TaxpayerData> = call(SourceCode.PB) {
        http.client.get().uri { it.path("/pb/v1/taxpayer").queryParam("inn", inn).build() }
            .retrieve().onStatus(HttpStatusCode::is5xxServerError) { _, r -> unavailable(SourceCode.PB, r.statusCode) }
            .body(TaxpayerData::class.java)!!
    }

    fun statements(inn: String): SourceResult<StatementsData> = call(SourceCode.GIRBO) {
        http.client.get().uri { it.path("/girbo/v1/statements").queryParam("inn", inn).build() }
            .retrieve().onStatus(HttpStatusCode::is5xxServerError) { _, r -> unavailable(SourceCode.GIRBO, r.statusCode) }
            .body(StatementsData::class.java)!!
    }

    fun creditReport(inn: String, consentDate: LocalDate): SourceResult<BkiReportData> = call(SourceCode.BKI) {
        http.client.post().uri("/bki/v1/reports")
            .body(mapOf("inn" to inn, "consentDate" to consentDate.toString(), "purpose" to "Рассмотрение кредитной заявки"))
            .retrieve().onStatus(HttpStatusCode::is5xxServerError) { _, r -> unavailable(SourceCode.BKI, r.statusCode) }
            .body(BkiReportData::class.java)!!
    }

    fun turnover(inn: String): SourceResult<TurnoverData> = call(SourceCode.ABS) {
        http.client.get().uri("/abs/v1/clients/{inn}/turnover", inn)
            .retrieve().onStatus(HttpStatusCode::is5xxServerError) { _, r -> unavailable(SourceCode.ABS, r.statusCode) }
            .body(TurnoverData::class.java)!!
    }

    private fun unavailable(source: SourceCode, status: HttpStatusCode): Nothing =
        throw SourceUnavailableException(source.name, "${source.title}: HTTP ${status.value()}")

    private fun <T> call(source: SourceCode, block: () -> T): SourceResult<T> {
        val breaker = breakers.circuitBreaker(source.name)
        return try {
            SourceResult.Ok(breaker.executeCallable {
                try {
                    block()
                } catch (e: ResourceAccessException) {
                    throw SourceUnavailableException(source.name, "${source.title}: нет ответа за отведённое время")
                }
            })
        } catch (e: CallNotPermittedException) {
            log.warn("{}: circuit breaker открыт — запрос не отправлен", source)
            SourceResult.Unavailable("${source.title}: источник временно отключён после серии сбоев")
        } catch (e: SourceUnavailableException) {
            log.warn("{}: {}", source, e.message)
            SourceResult.Unavailable(e.message ?: "${source.title} недоступен")
        } catch (e: HttpClientErrorException) {
            if (e.statusCode == HttpStatus.NOT_FOUND) SourceResult.NotFound("${source.title}: нет данных")
            else SourceResult.Unavailable("${source.title}: запрос отклонён (HTTP ${e.statusCode.value()})")
        }
    }
}
