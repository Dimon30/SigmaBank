package ru.smartcredit.api

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** Модель сценарных проверок отделена от сетевой группировки; сырой контракт проверяет ApiViewContractTest. */
fun apiContractView(node: JsonNode, mapper: JsonMapper): JsonNode {
    val out = mapper.createObjectNode()
    fun fields(part: JsonNode) { part.properties().forEach { (key, value) -> out.set(key, value) } }
    if (node.has("details") && node.has("terms") && node.has("credit")) {
        val details = node.get("details")
        fields(details.get("identity")); fields(details.get("form")); fields(details.get("lifecycle"))
        fields(node.get("terms")); fields(node.get("credit").get("review"))
        out.set("offer", node.get("credit").get("offer")); out.set("contract", node.get("credit").get("contract"))
        out.set("documents", node.get("documents")); out.set("timeline", node.get("timeline"))
        return out
    }
    if (node.has("context") && node.has("sourcesSection") && node.has("credit")) {
        val context = node.get("context"); val sources = node.get("sourcesSection"); val credit = node.get("credit")
        out.set("application", context.get("application").get("details"))
        out.set("actions", context.get("application").get("actions")); out.set("company", context.get("company"))
        out.set("documents", context.get("documents"))
        for (key in listOf("taxpayer", "statements", "creditReport", "turnover")) out.set(key, sources.get(key))
        out.set("sources", sources.get("states")); fields(credit.get("assessment"))
        out.set("scoring", credit.get("scoring")); out.set("contract", credit.get("contract")); out.set("timeline", node.get("timeline"))
        return out
    }
    return node
}
