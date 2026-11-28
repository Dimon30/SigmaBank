package ru.smartcredit.mocks

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import ru.smartcredit.mocks.sources.OperationJournal
import ru.smartcredit.mocks.sources.SignatureResponse
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import java.time.OffsetDateTime
import java.util.UUID

@SpringBootTest(properties=["mocks.latency-ms=0"])
class OperationJournalTest(@Autowired private val json: JsonMapper) {
    @TempDir lateinit var dir: Path
    @Test fun `external result survives journal restart and repeat cannot execute side effect`() {
        val id=UUID.randomUUID().toString()
        val expected=SignatureResponse("signature","PEP","a".repeat(64),OffsetDateTime.now())
        val first=OperationJournal(dir.toString(),json).once("sign",id,SignatureResponse::class.java) { expected }
        val replay=OperationJournal(dir.toString(),json).once("sign",id,SignatureResponse::class.java) { error("duplicate side effect") }
        assertThat(replay.signatureId).isEqualTo(first.signatureId)
        assertThat(replay.documentHash).isEqualTo(first.documentHash)
        assertThat(replay.signedAt.toInstant()).isEqualTo(first.signedAt.toInstant())
    }
}
