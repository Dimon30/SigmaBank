package ru.smartcredit.api.runtime

import org.springframework.boot.context.properties.ConfigurationProperties

/** all keeps the single-process development/test mode; deployment assigns one role per process. */
@ConfigurationProperties("app.runtime")
data class RuntimeRole(val role: String = "all", val asynchronous: Boolean = false) {
    init { require(role in setOf("all", "api", "credit", "document", "events", "assistant", "migration")) }
    fun runs(name: String) = role == "all" || role == name
}
