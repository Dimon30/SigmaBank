package ru.smartcredit.api.observability

import org.springframework.boot.health.actuate.endpoint.HealthEndpoint
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** Сохраняет прежний health URL после переноса Actuator во внутреннюю сеть. */
@RestController
class PublicHealth(private val health: HealthEndpoint) {
    @GetMapping("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")
    fun health(): ResponseEntity<Map<String, String>> {
        val status = health.health().status.code
        return ResponseEntity.status(if (status == "UP") 200 else 503).body(mapOf("status" to status))
    }
}
