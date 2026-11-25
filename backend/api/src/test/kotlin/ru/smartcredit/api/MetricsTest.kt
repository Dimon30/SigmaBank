package ru.smartcredit.api

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.observability.RuntimeMetrics
import java.time.Duration

class MetricsTest : ApiTest() {
    @Test
    fun `browser accepts finite bounded dimensions but rejects IDs and non finite values`() {
        mvc.post("/api/v1/telemetry/vitals") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"app":"client-web","screen":"login","name":"LCP","value":123.0}"""
        }.andExpect { status { isNoContent() } }
        mvc.post("/api/v1/telemetry/vitals") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"app":"client-web","screen":"application-123","name":"LCP","value":123.0}"""
        }.andExpect { status { isBadRequest() } }
        mvc.post("/api/v1/telemetry/vitals") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"app":"client-web","screen":"login","name":"LCP","value":-1.0}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `public API does not expose scrape endpoint and health remains available`() {
        mvc.get("/actuator/health").andExpect { status { isOk() }; jsonPath("$.status") { value("UP") } }
        val status = mvc.get("/actuator/prometheus").andReturn().response.status
        assertThat(status).isIn(401, 403, 404)
    }
}

class MetricsTransactionTest {
    @Test
    fun `a rolled back transaction never publishes a completed transition`() {
        val registry = SimpleMeterRegistry()
        val metrics = RuntimeMetrics(registry, mockk<JdbcClient>(), "test")
        TransactionSynchronizationManager.initSynchronization()
        try {
            metrics.committed { metrics.duration("test.transition", "CHECK", Duration.ofSeconds(1)) }
            assertThat(registry.find("test.transition").timer()).isNull()
            // Rollback: no afterCommit callbacks.
        } finally {
            TransactionSynchronizationManager.clearSynchronization()
        }
        assertThat(registry.find("test.transition").timer()).isNull()
        TransactionSynchronizationManager.initSynchronization()
        try {
            metrics.committed { metrics.duration("test.transition", "CHECK", Duration.ofSeconds(1)) }
            TransactionSynchronizationManager.getSynchronizations().forEach { it.afterCommit() }
        } finally {
            TransactionSynchronizationManager.clearSynchronization()
        }
        assertThat(registry.get("test.transition").timer().count()).isEqualTo(1)
    }
}
