package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.Jsonb
import java.time.OffsetDateTime

@Service
class DossierReplyParser(private val json: Jsonb) {
    fun read(raw: String, model: String): DossierSummary? = runCatching {
        val node = json.tree(AssistantReplyText.extractJson(raw) ?: return@runCatching null)
        fun list(name: String, max: Int) = node.path(name).let { arr -> (0 until arr.size()).map { AssistantReplyText.cleanText(arr.get(it).asString("")) } }
            .filter { it.length in 3..300 }.take(max)
        val summary = AssistantReplyText.cleanText(node.path("summary").asString("")).takeIf { it.length in 20..800 } ?: return@runCatching null
        DossierSummary(summary, list("risks", 4), list("strengths", 3), list("questions", 3), AnswerSource.AI, model, OffsetDateTime.now())
    }.getOrNull()

}
