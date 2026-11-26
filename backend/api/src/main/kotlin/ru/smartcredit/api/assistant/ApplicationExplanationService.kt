package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.config.AppProperties
import java.util.UUID

@Service
class ApplicationExplanationService internal constructor(private val llm: LlmClient, private val context: ApplicationExplanationContext, private val json: Jsonb, private val props: AppProperties) {
    fun explain(user: CurrentUser, applicationId: UUID): Explanation {
        val input = context.read(user, applicationId)
        val ai = llm.chat(EXPLAIN_SYSTEM, json.write(input.facts), null, 220, props.llm.answerTimeout)
            ?.let(AssistantReplyText::cleanText)?.takeIf { it.length in 20..1200 }
        return if (ai != null) Explanation(ai, AnswerSource.AI, llm.model) else Explanation(input.template, AnswerSource.TEMPLATE, null)
    }

    companion object {
        private val EXPLAIN_SYSTEM = """
            Ты помощник в кредитном кабинете банка для малого бизнеса. Объясни клиенту простыми словами, что происходит
            с его заявкой и что ему сделать дальше. Используй только переданные факты, ничего не добавляй и не обещай.
            Не меняй цифры и условия. 2–4 коротких предложения, без приветствия, без списков, по-русски.
        """.trimIndent()

    }
}
