package ru.smartcredit.api.runtime
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicLong
import org.springframework.scheduling.annotation.Scheduled
@Component
class BackgroundJobMetrics(private val jdbc: JdbcClient, registry: MeterRegistry) {
    private val counts=mutableMapOf<Pair<String,String>,AtomicLong>()
    init { for (kind in listOf("DOCUMENT","SIGN","LLM")) for (state in listOf("PENDING","RUNNING","FAILED")) {
        val value=AtomicLong();counts[kind to state]=value
        Gauge.builder("background.jobs",value) { it.get().toDouble() }.tags("kind",kind,"state",state).register(registry)
    } }
    @Scheduled(fixedDelay=10000)
    fun update() {
        val result=jdbc.sql("select kind,state,count(*) as n from background_jobs group by kind,state")
            .query { r,_ -> (r.getString("kind") to r.getString("state")) to r.getLong("n") }.list().toMap()
        counts.forEach { (key,value) -> value.set(result[key] ?: 0) }
    }
}
