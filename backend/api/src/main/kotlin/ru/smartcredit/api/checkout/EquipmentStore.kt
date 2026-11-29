package ru.smartcredit.api.checkout

import ru.smartcredit.api.common.BadRequestException

/** Prices and names are authoritative on the server. Each confirmed order keeps its own snapshot. */
internal object EquipmentStore {
    const val merchant = "Станки для бизнеса"
    const val agentLogin = "demo-agent"
    const val product = "INVESTMENT"
    private const val baseSku = "CNC_BASE"
    val catalog = StoreCatalog(merchant, listOf(
        CatalogItem(baseSku, "Станок с ЧПУ и обязательная установка", "17000000".toBigDecimal(), AdjustmentRole.PLEDGED),
        CatalogItem("FEEDER", "Модуль автоматической подачи", "5000000".toBigDecimal(), AdjustmentRole.OPTIONAL, setOf(baseSku)),
    ))

    fun resolve(selection: OrderSelection): List<OrderLine> {
        val selected = selection.items.associateBy { it.sku }
        if (selected.size != selection.items.size || baseSku !in selected ||
            selected.keys.any { sku -> catalog.items.none { it.sku == sku } } ||
            selected.values.any { it.quantity !in 1..5 }) {
            throw BadRequestException("BAD_ORDER", "Проверьте комплект: станок обязателен, количество каждой позиции — от 1 до 5")
        }
        return catalog.items.mapNotNull { item ->
            selected[item.sku]?.let { OrderLine(item.sku, item.name, item.unitPriceRub, it.quantity) }
        }
    }
}
