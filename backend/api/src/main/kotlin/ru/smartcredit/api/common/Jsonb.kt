package ru.smartcredit.api.common

import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/** Чтение и запись колонок jsonb (в SQL — cast(:param as jsonb)). */
@Component
class Jsonb(val mapper: JsonMapper) {
    fun write(value: Any?): String = mapper.writeValueAsString(value)

    fun tree(json: String?): JsonNode = if (json.isNullOrBlank()) mapper.createObjectNode() else mapper.readTree(json)

    fun <T> read(json: String, type: Class<T>): T = mapper.readValue(json, type)

    fun <T> readList(json: String?, type: Class<T>): List<T> =
        if (json.isNullOrBlank()) emptyList()
        else mapper.readValue(json, mapper.typeFactory.constructCollectionType(List::class.java, type))

    /** Обновление JSON-колонки: поля patch перекрывают сохранённые; null удаляет поле. */
    fun patch(stored: String, patch: JsonNode?): String {
        val current = tree(stored) as ObjectNode
        return write(patch?.let { merge(current, it) } ?: current)
    }

    private fun merge(target: ObjectNode, patch: JsonNode): ObjectNode {
        patch.properties().forEach { (key, value) ->
            val current = target.get(key)
            when {
                value.isNull -> target.remove(key)
                value.isObject && current != null && current.isObject -> merge(current as ObjectNode, value)
                else -> target.set(key, value)
            }
        }
        return target
    }
}
