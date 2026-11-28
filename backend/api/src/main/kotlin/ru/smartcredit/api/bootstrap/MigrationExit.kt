package ru.smartcredit.api.bootstrap

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import org.springframework.core.annotation.Order
import org.springframework.core.Ordered
import org.springframework.beans.factory.ObjectProvider
import org.springframework.jdbc.core.simple.JdbcClient
import ru.smartcredit.api.runtime.RuntimeRole
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.S3DocumentStorage
import java.nio.file.Path
import java.nio.file.Files

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
class MigrationExit(private val role: RuntimeRole, private val storage: ObjectProvider<S3DocumentStorage>,
    private val jdbc: JdbcClient, private val props: AppProperties) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        if (role.role!="migration") return
        storage.ifAvailable { s3 ->
            s3.ensureBucket()
            val root=Path.of(props.documents.dir).toAbsolutePath().normalize()
            jdbc.sql("select storage_key from documents").query { r,_ -> r.getString("storage_key") }.list().forEach { key ->
                if (!s3.exists(key)) {
                    val file=root.resolve(key).normalize()
                    check(file.startsWith(root) && Files.isRegularFile(file)) { "Cannot migrate existing document $key: mount the legacy document volume" }
                    s3.put(key,Files.readAllBytes(file))
                }
            }
        }
        kotlin.system.exitProcess(0)
    }
}
