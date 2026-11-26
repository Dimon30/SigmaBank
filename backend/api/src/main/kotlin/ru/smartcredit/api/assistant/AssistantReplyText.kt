package ru.smartcredit.api.assistant

internal object AssistantReplyText {
    fun extractJson(raw: String): String? {
        val text = withoutReasoning(raw)
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start >= 0 && end > start) text.substring(start, end + 1) else null
    }

    /** Ответ модели без служебной разметки рассуждений и лишних пробелов. */
    fun cleanText(text: String) = withoutReasoning(text)
        .replace(Regex("\\s+"), " ").trim()

    private fun withoutReasoning(raw: String) = raw.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
}
