package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.assessment.ScoringResultRepository
import ru.smartcredit.api.assessment.Factor
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.backoffice.ScoringView
import ru.smartcredit.api.common.Jsonb
import java.util.UUID

@Service
class DossierScoringQuery(private val scoringResults: ScoringResultRepository, private val json: Jsonb) {
    fun read(id: UUID): ScoringView? {
        val scoring = scoringResults.latestScoring(id)
        return scoring?.let {
                val grade = Grade.valueOf(it.grade)
                ScoringView(it.score, it.grade, it.pd, grade.qualityCategory, it.modelVersion,
                    json.readList(it.factors, Factor::class.java), it.createdAt)
            }
    }
}
