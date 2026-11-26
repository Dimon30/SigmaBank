package ru.smartcredit.api.assessment

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import java.time.OffsetDateTime
import java.util.UUID

/** Результаты скоринга и снимки его входных данных. Запись использует транзакцию вызывающего сценария. */
@Repository
class ScoringResultRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    fun saveScoring(applicationId: UUID, result: ScoreResult, inputs: AssessmentInput): Long =
        jdbc.sql(
            """
            insert into scoring_results (application_id, model_version, score, grade, pd, factors, inputs)
            values (:app, :model, :score, :grade, :pd, cast(:factors as jsonb), cast(:inputs as jsonb))
            returning id
            """,
        )
            .param("app", applicationId).param("model", result.modelVersion).param("score", result.score)
            .param("grade", result.grade.name).param("pd", result.grade.pd).param("factors", json.write(result.factors))
            .param("inputs", json.write(inputs))
            .query(Long::class.java).single()

    fun latestScoring(applicationId: UUID): StoredScoring? =
        jdbc.sql("select * from scoring_results where application_id = :app order by id desc limit 1")
            .param("app", applicationId)
            .query { rs, _ ->
                StoredScoring(
                    rs.getLong("id"), rs.getString("model_version"), rs.getInt("score"), rs.getString("grade"),
                    rs.getBigDecimal("pd"), rs.getString("factors"), rs.getString("inputs"),
                    rs.getObject("created_at", OffsetDateTime::class.java),
                )
            }.optional().orElse(null)
}
