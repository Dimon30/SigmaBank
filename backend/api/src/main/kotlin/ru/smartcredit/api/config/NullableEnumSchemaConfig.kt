package ru.smartcredit.api.config

import io.swagger.v3.oas.models.media.Schema
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** JSON Schema 2020-12 checks enum independently of type: nullable enums must list null too. */
@Configuration
class NullableEnumSchemaConfig {
    @Bean
    fun nullableEnumSchemas() = OpenApiCustomizer { api ->
        api.components?.schemas?.values.orEmpty().forEach(::normalize)
    }

    private fun normalize(schema: Schema<*>) {
        if (schema.types?.contains("null") == true && schema.enum != null && !schema.enum.contains(null)) {
            @Suppress("UNCHECKED_CAST")
            val nullable = schema as Schema<Any?>
            nullable.enum = (nullable.enum + listOf(null)).toMutableList()
        }
        children(schema).forEach(::normalize)
    }

    private fun children(schema: Schema<*>): List<Schema<*>> = buildList {
        addAll(schema.properties?.values.orEmpty())
        schema.items?.let { add(it) }
        addAll(schema.anyOf.orEmpty())
        addAll(schema.oneOf.orEmpty())
        addAll(schema.allOf.orEmpty())
        (schema.additionalProperties as? Schema<*>)?.let { add(it) }
    }
}
