package ru.smartcredit.mocks.sources

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.UUID

@Component
class OperationJournal(@Value("\${MOCKS_OPERATIONS_DIR:\${java.io.tmpdir}/sigma-mock-operations}") dir: String,
    private val json: JsonMapper) {
    private val root=Path.of(dir)
    @Synchronized fun <T : Any> get(kind: String, id: String, type: Class<T>): T? {
        val file=root.resolve("$kind-${UUID.fromString(id)}.json")
        return if (Files.exists(file)) json.readValue(Files.readString(file),type) else null
    }
    @Synchronized fun <T : Any> once(kind: String, id: String, type: Class<T>, action: () -> T): T {
        Files.createDirectories(root)
        FileChannel.open(root.resolve("journal.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                get(kind,id,type)?.let { return it }
                val result=action()
                val tmp=Files.createTempFile(root,"operation-",".tmp")
                Files.writeString(tmp,json.writeValueAsString(result))
                Files.move(tmp,root.resolve("$kind-${UUID.fromString(id)}.json"),StandardCopyOption.ATOMIC_MOVE)
                return result
            }
        }
    }
}
