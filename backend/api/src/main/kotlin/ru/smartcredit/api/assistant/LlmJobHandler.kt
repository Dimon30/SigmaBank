package ru.smartcredit.api.assistant

import org.springframework.stereotype.Component
import ru.smartcredit.api.runtime.*
import ru.smartcredit.api.common.Jsonb
import java.time.Duration

@Component
class LlmJobHandler(private val jobs: BackgroundJobs, private val llm: LlmClient, private val json: Jsonb) : BackgroundHandler {
    override val kind="LLM"
    override val role="assistant"
    override fun execute(job: BackgroundJob) {
        val p=json.tree(job.payload)
        val schema=if (p.path("schema").isNull) null else json.read(p.path("schema").toString(),Map::class.java) as Map<String,Any?>
        val result=llm.chat(p.path("system").asString(),p.path("user").asString(),schema,p.path("maxTokens").asInt(),Duration.ofMillis(p.path("timeoutMs").asLong()))
        jobs.complete(job,result ?: "")
    }
}
