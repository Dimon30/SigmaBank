package ru.smartcredit.api.runtime

import org.junit.jupiter.api.Test
import org.assertj.core.api.Assertions.*
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import ru.smartcredit.api.ApiTest
import java.util.UUID

class BackgroundJobsIntegrationTest : ApiTest() {
    @Autowired lateinit var jobs: BackgroundJobs
    @Autowired lateinit var jdbc: JdbcClient
    @Test fun `expired owner cannot acknowledge a task reclaimed by another worker`() {
        val kind="TEST-${UUID.randomUUID()}"
        val id=jobs.enqueue(kind,kind,"{}")
        val old=jobs.claim(kind)!!
        jdbc.sql("update background_jobs set lease_until=now()-interval '1 second' where id=:id").param("id",id).update()
        val fresh=jobs.claim(kind)!!
        assertThat(fresh.token).isNotEqualTo(old.token)
        assertThat(jobs.heartbeat(old)).isFalse()
        var staleWrites=false
        assertThat(jobs.complete(old) { staleWrites=true }).isFalse()
        assertThat(staleWrites).isFalse()
        assertThat(jobs.complete(fresh,"ok")).isTrue()
        assertThat(jobs.result(id)).isEqualTo("ok")
    }
    @Test fun `business failure rolls back acknowledgement and its writes`() {
        val key="TEST-${UUID.randomUUID()}"
        val id=jobs.enqueue(key,key,"{}")
        val job=jobs.claim(key)!!
        assertThatThrownBy { jobs.complete(job) {
            jdbc.sql("update background_jobs set result='partial' where id=:id").param("id",id).update()
            error("rollback")
        } }.isInstanceOf(IllegalStateException::class.java)
        assertThat(jobs.state(key)).isEqualTo("RUNNING")
        assertThat(jobs.result(id)).isNull()
        assertThat(jobs.complete(job,"complete")).isTrue()
    }
    @Test fun `duplicate submission keeps stable identifier and original payload`() {
        val key="TEST-${UUID.randomUUID()}"
        val id=jobs.enqueue(key,key,"{\"value\":1}")
        assertThat(jobs.enqueue(key,key,"{\"value\":2}")).isEqualTo(id)
        assertThat(jobs.claim(key)!!.payload).contains("1")
    }
}
