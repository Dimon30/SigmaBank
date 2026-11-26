package ru.smartcredit.api.assessment.query

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class AssessmentSourceQueryTest {
    @Test
    fun `чтение отчётности не разбирает JSON другого успешного источника и сохраняет ошибку при его явном чтении`() {
        val sourceResults = mockk<SourceResultRepository>()
        val json = Jsonb(JsonMapper.builder().addModule(KotlinModule.Builder().build()).build())
        val id = UUID.randomUUID()
        val now = OffsetDateTime.now()
        val statements = StatementsData("0199100220", 2025, emptyMap(), mapOf("2110" to BigDecimal("14000000")))
        every { sourceResults.sources(id) } returns listOf(
            StoredSourceResult(SourceCode.PB, "OK", "not JSON", 1, null, now),
            StoredSourceResult(SourceCode.GIRBO, "OK", json.write(statements), 2, null, now),
        )

        val snapshot = AssessmentSourceQueryService(sourceResults, json).read(id)

        assertThat(snapshot.statements).isEqualTo(statements)
        assertThat(snapshot.states.map { it.source }).containsExactly(SourceCode.PB, SourceCode.GIRBO)
        assertThatThrownBy { snapshot.taxpayer }.isInstanceOf(Exception::class.java)
    }
}
