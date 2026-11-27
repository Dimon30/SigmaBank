package ru.smartcredit.api.document

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.ConflictException

/** Долговечные задачи файлов: успешное сохранение документа отменяет UPLOAD в той же транзакции. */
@Repository
class DocumentFileTasks(private val jdbc: JdbcClient) {
    fun stageUpload(key: String) {
        jdbc.sql("insert into document_file_tasks(storage_key, kind, available_at) values (:key, 'UPLOAD', now() + interval '1 hour')")
            .param("key", key).update()
    }

    fun keepUpload(key: String) {
        val removed = jdbc.sql("delete from document_file_tasks where storage_key = :key and kind = 'UPLOAD'")
            .param("key", key).update()
        if (removed != 1) throw ConflictException("UPLOAD_EXPIRED", "Загрузка прервалась — приложите файл ещё раз")
    }

    fun enqueueDeletion(key: String) {
        jdbc.sql("""insert into document_file_tasks(storage_key, kind, available_at) values (:key, 'DELETE', now())
            on conflict (storage_key) do update set kind = 'DELETE', available_at = now()""")
            .param("key", key).update()
    }

    /** Поздно завершившаяся загрузка тоже очищается, но закреплённый документ не затрагивается. */
    fun discardUpload(key: String) {
        jdbc.sql("""insert into document_file_tasks(storage_key, kind, available_at)
            select :key, 'DELETE', now() where not exists(select 1 from documents where storage_key = :key)
            on conflict(storage_key) do update set kind = 'DELETE', available_at = now()
            where document_file_tasks.kind = 'UPLOAD'""").param("key", key).update()
    }

    fun due(): List<String> = jdbc.sql("select storage_key from document_file_tasks where available_at <= now() order by available_at limit 100")
        .query { rs, _ -> rs.getString("storage_key")!! }.list()

    fun cancelReferenced(key: String) {
        jdbc.sql("delete from document_file_tasks t where storage_key = :key and exists(select 1 from documents d where d.storage_key = t.storage_key)")
            .param("key", key).update()
    }

    /** Короткая аренда позволяет продолжить очистку после остановки процесса. */
    fun claim(key: String): Boolean = jdbc.sql("""update document_file_tasks set kind = 'DELETE', available_at = now() + interval '2 minutes'
        where storage_key = :key and available_at <= now()""").param("key", key).update() == 1

    fun complete(key: String) {
        jdbc.sql("delete from document_file_tasks where storage_key = :key and kind = 'DELETE'").param("key", key).update()
    }

    fun retry(key: String) {
        jdbc.sql("""update document_file_tasks set attempts = attempts + 1,
            available_at = now() + interval '30 seconds' * least(attempts + 1, 10) where storage_key = :key""")
            .param("key", key).update()
    }
}
