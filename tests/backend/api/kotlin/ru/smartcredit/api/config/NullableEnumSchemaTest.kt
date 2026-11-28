package ru.smartcredit.api.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.media.Schema
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class NullableEnumSchemaTest {
    @Test fun `nullable enum lists null but nonnullable enum does not change`() {
        val nullable = Schema<String>().apply { types = setOf("string", "null"); enum = mutableListOf("APPROVED", "REJECTED") }
        val required = Schema<String>().apply { types = setOf("string"); enum = mutableListOf("APPROVED") }
        val already = Schema<Any?>().apply { types = setOf("string", "null"); enum = mutableListOf("APPROVED", null) }
        val root = Schema<Any>().apply {
            addProperty("recommendation", nullable)
            addProperty("status", required)
            addProperty("previous", already)
        }
        val api = OpenAPI().components(Components().addSchemas("QueueItem", root))
        val customizer = NullableEnumSchemaConfig().nullableEnumSchemas()
        customizer.customise(api)
        customizer.customise(api)
        assertThat(nullable.enum).containsExactly("APPROVED", "REJECTED", null)
        assertThat(required.enum).containsExactly("APPROVED")
        assertThat(already.enum).containsExactly("APPROVED", null)
    }
    @Test fun `nullable enums in arrays unions and dictionaries are also normalized`() {
        fun value() = Schema<String>().apply { types = setOf("string", "null"); enum = mutableListOf("A") }
        val arrayItem = value(); val unionItem = value(); val oneItem = value(); val allItem = value(); val mapItem = value()
        val root = Schema<Any>().apply {
            items = arrayItem; anyOf = listOf(unionItem); oneOf = listOf(oneItem); allOf = listOf(allItem); additionalProperties = mapItem
        }
        NullableEnumSchemaConfig().nullableEnumSchemas().customise(OpenAPI().components(Components().addSchemas("Example", root)))
        for (item in listOf(arrayItem, unionItem, oneItem, allItem, mapItem)) assertThat(item.enum).containsExactly("A", null)
        NullableEnumSchemaConfig().nullableEnumSchemas().customise(OpenAPI())
    }
}
