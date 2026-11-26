package ru.smartcredit.mocks.registry

import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.KotlinModule
import java.time.LocalDate

/** Данные демо-клиентов хранятся отдельно от правил генерации и поведения источников. */
internal object DemoCatalog {
    fun read(): List<CompanyProfile> {
        val json = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
        val resource = requireNotNull(DemoCatalog::class.java.getResourceAsStream("/demo/company-profiles.json"))
        return resource.use { stream ->
            val tree = json.readTree(stream)
            (0 until tree.size()).map { index ->
                val node = tree.get(index)
                (node.path("extract") as ObjectNode).put("extractDate", LocalDate.now().toString())
                json.treeToValue(node, CompanyProfile::class.java)
            }
        }
    }
}
