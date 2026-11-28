package ru.smartcredit.api.runtime

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.document.S3DocumentStorage
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

class S3DocumentStorageTest {
    @Test fun `independent clients share objects through S3 HTTP and sign every operation`() {
        val objects=ConcurrentHashMap<String,ByteArray>()
        val signed=mutableListOf<Boolean>()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/documents/") { ex ->
            signed.add(ex.requestHeaders.getFirst("Authorization")?.startsWith("AWS4-HMAC-SHA256") == true)
            val key=ex.requestURI.path
            when(ex.requestMethod) {
                "PUT" -> { objects[key]=ex.requestBody.readAllBytes();ex.sendResponseHeaders(200,-1) }
                "GET" -> { val bytes=objects[key]!!;ex.sendResponseHeaders(200,bytes.size.toLong());ex.responseBody.write(bytes) }
                "DELETE" -> { objects.remove(key);ex.sendResponseHeaders(204,-1) }
            }
            ex.close()
        }
        server.start()
        try {
            val endpoint="http://127.0.0.1:${server.address.port}"
            S3DocumentStorage(endpoint,"documents","test","test-secret","us-east-1").use { api ->
                S3DocumentStorage(endpoint,"documents","test","test-secret","us-east-1").use { worker ->
                    api.put("application/report.pdf","report".toByteArray())
                    assertThat(worker.get("application/report.pdf")).isEqualTo("report".toByteArray())
                    worker.delete("application/report.pdf")
                    assertThat(objects).isEmpty()
                    assertThat(signed).containsOnly(true).hasSize(3)
                }
            }
        } finally { server.stop(0) }
    }
}
