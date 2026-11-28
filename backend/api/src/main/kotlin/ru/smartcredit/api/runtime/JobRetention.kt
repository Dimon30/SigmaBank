package ru.smartcredit.api.runtime
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
@Component
class JobRetention(private val jdbc: JdbcClient, private val runtime: RuntimeRole) {
    @Scheduled(fixedDelay=300000)
    fun clean() {
        if (!runtime.runs("assistant")) return
        jdbc.sql("delete from background_jobs where kind='LLM' and state in ('DONE','FAILED') and updated_at<now()-interval '10 minutes'").update()
        jdbc.sql("delete from background_jobs where kind='DOCUMENT' and state='DONE' and updated_at<now()-interval '7 days'").update()
    }
}
