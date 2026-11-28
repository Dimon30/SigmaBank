package ru.smartcredit.api.assistant.budget

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.common.Jsonb
import tools.jackson.databind.json.JsonMapper

class RouterAiTariffsTest {
    private val json = Jsonb(JsonMapper.builder().build())
    private val tariffs = RouterAiTariffs(json)
    private val catalog = """{"id":"a/b","architecture":{"output_modalities":["text"]},"endpoints":[{
        "tag":"first","status":0,"context_length":1000,"max_completion_tokens":128,
        "supported_parameters":["max_tokens","response_format"],"variable_pricings":[],
        "pricing":{"prompt":0.0001,"completion":"0.001","input_cache_read":0.00005},
        "pricing_units":{"prompt":"token","completion":"token","input_cache_read":"token"}}]}"""
    private fun quote(text: String) = tariffs.select(json.tree(text), "a/b", 100)

    @Test fun `quote includes the full context and requested output before sending`() {
        assertThat(quote(catalog)?.provider).isEqualTo("first")
        assertThat(quote(catalog)?.maxCostRub).isEqualByComparingTo("0.25")
    }

    @Test fun `incomplete tiered or non token pricing does not authorize a paid call`() {
        listOf(catalog.replace("0.0001", "-1"), catalog.replace("0.0001", "null"),
            catalog.replace("\"token\"", "\"request\""), catalog.replace("1000", "0"),
            catalog.replace("128", "64"), catalog.replace("[]", "[{}]"),
            catalog.replace("input_cache_read", "per_request"), catalog.replace("a/b", "a/c"),
            catalog.replace("\"text\"", "\"image\"")).forEach { assertThat(quote(it)).isNull() }
    }
}
