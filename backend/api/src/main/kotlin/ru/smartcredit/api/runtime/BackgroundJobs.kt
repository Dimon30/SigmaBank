package ru.smartcredit.api.runtime

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

data class BackgroundJob(val id: UUID, val kind: String, val payload: String, val token: UUID, val attempts: Int)

@Repository
class BackgroundJobs(private val jdbc: JdbcClient, private val tx: TransactionTemplate) {
    fun enqueue(kind: String, key: String, payload: String): UUID = tx.execute {
        jdbc.sql("select pg_advisory_xact_lock(hashtext(:kind))").param("kind",kind).query { _,_ -> Unit }.list()
        val existing=jdbc.sql("select id from background_jobs where dedupe_key=:key").param("key",key).query(java.util.UUID::class.java).optional().orElse(null)
        val pending=jdbc.sql("select count(*) from background_jobs where kind=:kind and state in ('PENDING','RUNNING')").param("kind",kind).query(Long::class.java).single()
        if (existing==null && pending>=1000) throw ru.smartcredit.api.common.ApiException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"QUEUE_FULL","Очередь обработки заполнена — попробуйте позже")
        jdbc.sql("""insert into background_jobs(id,kind,dedupe_key,payload) values (:id,:kind,:key,cast(:payload as jsonb))
            on conflict(dedupe_key) do update set
                state=case when background_jobs.state='FAILED' then 'PENDING' else background_jobs.state end,
                attempts=case when background_jobs.state='FAILED' then 0 else background_jobs.attempts end,
                run_at=case when background_jobs.state='FAILED' then now() else background_jobs.run_at end returning id""")
            .param("id",UUID.randomUUID()).param("kind",kind).param("key",key).param("payload",payload).query(UUID::class.java).single()
    }!!
    fun claim(kind: String): BackgroundJob? = jdbc.sql("""update background_jobs set state='RUNNING', attempts=attempts+1,
        lease_token=:token, lease_until=now()+interval '2 minutes', updated_at=now()
        where id=(select id from background_jobs where kind=:kind and
          ((state='PENDING' and run_at<=now()) or (state='RUNNING' and lease_until<now()))
          order by run_at for update skip locked limit 1)
        returning id,kind,payload,lease_token,attempts""")
        .param("kind",kind).param("token",UUID.randomUUID()).query { r,_ -> BackgroundJob(r.getObject("id",UUID::class.java),r.getString("kind"),r.getString("payload"),r.getObject("lease_token",UUID::class.java),r.getInt("attempts")) }.optional().orElse(null)
    fun heartbeat(job: BackgroundJob) = jdbc.sql("""update background_jobs set lease_until=clock_timestamp()+interval '2 minutes'
        where id=:id and lease_token=:token and state='RUNNING' and lease_until>clock_timestamp()""")
        .param("id",job.id).param("token",job.token).update() == 1
    /** Fence the owner and commit business writes together with acknowledgement. */
    fun complete(job: BackgroundJob, result: String? = null, lockParent: () -> Unit = {}, action: () -> Unit = {}): Boolean = tx.execute {
        lockParent()
        val owner = jdbc.sql("""select count(*) from (select id from background_jobs where id=:id and lease_token=:token
            and state='RUNNING' and lease_until>clock_timestamp() for update) q""")
            .param("id",job.id).param("token",job.token).query(Long::class.java).single()
        if (owner != 1L) return@execute false
        action()
        jdbc.sql("update background_jobs set state='DONE',result=:result,lease_token=null,lease_until=null,updated_at=now() where id=:id")
            .param("id",job.id).param("result",result).update()
        true
    } ?: false
    fun failed(job: BackgroundJob, lockParent: () -> Unit = {}, terminal: () -> Unit = {}) = tx.executeWithoutResult {
        val exhausted = job.attempts >= 5
        if (exhausted) lockParent()
        if (!heartbeat(job)) return@executeWithoutResult
        if (exhausted) terminal()
        jdbc.sql("""update background_jobs set state=case when attempts>=5 then 'FAILED' else 'PENDING' end,
            run_at=now()+make_interval(secs=>least(300,attempts*attempts)+random()*3),lease_token=null,lease_until=null,
            last_error='Processing failed',updated_at=now() where id=:id and lease_token=:token and state='RUNNING'""")
            .param("id",job.id).param("token",job.token).update()
    }
    fun state(key: String): String? = jdbc.sql("select state from background_jobs where dedupe_key=:key")
        .param("key",key).query(String::class.java).optional().orElse(null)

    fun result(id: UUID): String? = jdbc.sql("select result from background_jobs where id=:id and state='DONE'")
        .param("id",id).query(String::class.java).optional().orElse(null)
}
