package ru.smartcredit.mocks.common

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

/** Симулируемые внешние системы. */
enum class Source { EGRUL, PB, GIRBO, BKI, ABS, ESIGN }

enum class FaultMode { NONE, TIMEOUT, ERROR }

data class Fault(val source: Source, val mode: FaultMode, val inn: String? = null)

class SourceUnavailableException(message: String) : RuntimeException(message)
class SourceBadRequestException(val code: String, message: String) : RuntimeException(message)

/**
 * Задержки и сбои внешних систем: чтобы на демо было видно движение конвейера,
 * а сбои можно было включить по команде и показать ретраи и ручное рассмотрение.
 */
@Component
class Simulation(@Value("\${mocks.latency-ms:400}") private val latencyMs: Long) {
    private val faults = ConcurrentHashMap<Source, Fault>()

    fun set(fault: Fault) {
        if (fault.mode == FaultMode.NONE) faults.remove(fault.source) else faults[fault.source] = fault
    }

    fun list(): List<Fault> = faults.values.toList()

    fun clear() = faults.clear()

    /** Вызывается в начале обработки каждого запроса к источнику. */
    fun before(source: Source, inn: String?, forced: FaultMode = FaultMode.NONE) {
        val fault = faults[source]?.takeIf { it.inn == null || it.inn == inn }?.mode ?: forced
        when (fault) {
            FaultMode.TIMEOUT -> {
                Thread.sleep(TIMEOUT_MS)
                throw SourceUnavailableException("$source: превышено время ответа")
            }
            FaultMode.ERROR -> throw SourceUnavailableException("$source: внутренняя ошибка источника")
            FaultMode.NONE -> if (latencyMs > 0) {
                Thread.sleep(latencyMs + ThreadLocalRandom.current().nextLong(latencyMs / 2 + 1))
            }
        }
    }

    companion object {
        /** Дольше любого разумного таймаута клиента. */
        const val TIMEOUT_MS = 30_000L
    }
}

@RestController
@RequestMapping("/admin/v1/faults")
@Tag(name = "admin", description = "Управление сбоями симулятора (для демонстрации отказоустойчивости)")
class FaultController(private val simulation: Simulation) {
    @GetMapping
    @Operation(summary = "Включённые сбои")
    fun list() = simulation.list()

    @PutMapping
    @Operation(summary = "Включить или выключить сбой источника (mode = NONE выключает); inn — только для одного клиента")
    fun set(@RequestBody fault: Fault): List<Fault> {
        simulation.set(fault)
        return simulation.list()
    }

    @DeleteMapping
    @Operation(summary = "Выключить все сбои")
    fun clear(): List<Fault> {
        simulation.clear()
        return simulation.list()
    }
}

data class MockError(val code: String, val message: String)

@RestControllerAdvice
class MockErrorHandler {
    @ExceptionHandler(SourceUnavailableException::class)
    fun unavailable(e: SourceUnavailableException) =
        ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(MockError("SOURCE_UNAVAILABLE", e.message.orEmpty()))

}

@RestControllerAdvice
class MockBadRequestHandler {
    @ExceptionHandler(SourceBadRequestException::class)
    fun badRequest(e: SourceBadRequestException) =
        ResponseEntity.status(HttpStatus.BAD_REQUEST).body(MockError(e.code, e.message.orEmpty()))
}
