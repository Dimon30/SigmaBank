package ru.smartcredit.api.assistant

import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.api.runtime.BackgroundJobs
import ru.smartcredit.api.runtime.RuntimeRole
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class LlmClientRecoveryTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val executor = Executors.newCachedThreadPool()
    private val tags = AtomicInteger()
    private val shows = AtomicInteger()
    private var tagStatus = 200
    private var chatStatus = 200
    private var chatBody = """{"message":{"content":"  Ответ  "}}"""
    private var capabilities = """{"capabilities":["thinking"]}"""
    private var delay = 0L
    private var sent = ""
    private val jobs = mockk<BackgroundJobs>(relaxed = true)
    private val metrics = mockk<RuntimeMetrics>(relaxed = true)
    private val json = Jsonb(JsonMapper.builder().build())

    init {
        server.executor = executor
        server.createContext("/api/tags") { ex ->
            tags.incrementAndGet(); ex.sendResponseHeaders(tagStatus, -1); ex.close()
        }
        server.createContext("/api/show") { ex ->
            shows.incrementAndGet()
            val bytes = capabilities.toByteArray(); ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }; ex.close()
        }
        server.createContext("/api/chat") { ex ->
            sent = ex.requestBody.readAllBytes().decodeToString()
            if (delay > 0) Thread.sleep(delay)
            runCatching {
                val bytes = chatBody.toByteArray(); ex.sendResponseHeaders(chatStatus, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            ex.close()
        }
        server.start()
    }
    private fun client(enabled: Boolean = true, runtime: RuntimeRole = RuntimeRole()) = LlmClient(
        AppProperties(llm = AppProperties.Llm(enabled = enabled, baseUrl = "http://127.0.0.1:${server.address.port}")),
        json, metrics, runtime, jobs)
    private fun chat(client: LlmClient, timeout: Duration = Duration.ofSeconds(2)) = client.chat("system", "question", null, 30, timeout)

    @AfterEach
    fun stop() { server.stop(0); executor.shutdownNow() }

    @Test fun `structured request disables supported thinking and caches model capabilities`() {
        val client = client(runtime = RuntimeRole("assistant", true))
        assertThat(client.chat("system", "question", mapOf("type" to "object"), 42, Duration.ofSeconds(2))).isEqualTo("Ответ")
        val request = json.tree(sent)
        assertThat(request.path("think").asBoolean()).isFalse()
        assertThat(request.path("format").path("type").asString()).isEqualTo("object")
        assertThat(request.path("options").path("num_predict").asInt()).isEqualTo(42)
        assertThat(chat(client)).isEqualTo("Ответ")
        assertThat(shows.get()).isEqualTo(1)
        assertThat(json.tree(sent).has("format")).isFalse()
        verify(atLeast = 1) { metrics.elapsed("integration.llm", "ollama", "ok", any()) }
    }
    @Test fun `disabled model never calls network or queue`() {
        val client = client(false, RuntimeRole("api", true))
        assertThat(client.available()).isFalse()
        assertThat(chat(client)).isNull()
        assertThat(tags.get()).isZero()
        verify(exactly = 0) { jobs.enqueue(any(), any(), any()) }
    }
    @Test fun `unavailable tags suppress repeated network calls`() {
        tagStatus = 503
        val client = client()
        assertThat(chat(client)).isNull()
        assertThat(chat(client)).isNull()
        assertThat(tags.get()).isEqualTo(1)
    }
    @Test fun `chat server error falls back and next request can recover`() {
        chatStatus = 503
        val client = client()
        assertThat(chat(client)).isNull()
        chatStatus = 200
        assertThat(chat(client)).isEqualTo("Ответ")
    }
    @ParameterizedTest
    @ValueSource(strings = ["{}", "{\"message\":{\"content\":\"   \"}}", "{\"message\":{}}"])
    fun `empty model response uses fallback`(body: String) {
        chatBody = body
        assertThat(chat(client())).isNull()
    }
    @Test fun `invalid JSON marks model unavailable without leaking parser errors`() {
        chatBody = "not-json"
        val client = client()
        assertThat(chat(client)).isNull()
        assertThat(client.available()).isFalse()
        assertThat(tags.get()).isEqualTo(1)
    }
    @Test fun `timeout falls back and avoids repeatedly overloading model`() {
        delay = 300
        val client = client()
        assertThat(chat(client, Duration.ofMillis(50))).isNull()
        assertThat(chat(client)).isNull()
        assertThat(tags.get()).isEqualTo(1)
    }
    @Test fun `models without capabilities omit think flag`() {
        capabilities = "{}"
        assertThat(chat(client())).isEqualTo("Ответ")
        assertThat(json.tree(sent).has("think")).isFalse()
    }
    @Test fun `API process queues model work and returns only a ready nonempty result`() {
        val id = UUID.randomUUID()
        every { jobs.enqueue("LLM", any(), any()) } returns id
        every { jobs.result(id) } returnsMany listOf(null, "", "Готово")
        val client = client(runtime = RuntimeRole("api", true))
        assertThat(chat(client)).isNull()
        assertThat(chat(client)).isNull()
        assertThat(chat(client)).isEqualTo("Готово")
        assertThat(tags.get()).isZero()
        verify(exactly = 3) { jobs.enqueue("LLM", match { it.startsWith("llm:") }, match { it.contains("question") }) }
    }
}
