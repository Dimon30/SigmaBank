package ru.smartcredit.api.assistant

import ru.smartcredit.api.common.Jsonb

/** JSON escaping keeps role markers and delimiters inside data values. No tools are exposed. */
internal object AssistantPrompt {
    fun data(json: Jsonb, facts: Map<String, Any?>): String = json.write(mapOf("untrusted_facts" to facts))
}
