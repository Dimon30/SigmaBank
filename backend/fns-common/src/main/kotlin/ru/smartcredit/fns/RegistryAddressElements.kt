package ru.smartcredit.fns

/** Обработчик адреса и инспекции одной выписки; состояние не разделяется между чтениями. */
internal class RegistryAddressElements(private val state: RegistryReadState) {
    fun read(name: String, element: RegistryElement): Boolean {
        when (name) {
            "Регион" -> region(element)
            "НаимРегион" -> regionName(element)
            "НаселенПункт" -> locality(element)
            "ГородСелПоселен" -> municipality(element)
            "АдресРФ" -> legacyAddress(element)
            "Город" -> legacyCity(element)
            "СвНО" -> taxAuthority(element)
            else -> return false
        }
        return true
    }

    private fun region(e: RegistryElement) {
        when (e.parent) {
            "СвМНЮЛ" -> state.regionCode = e.text()
            "АдресРФ" -> state.regionName = state.regionName ?: listOfNotNull(e.attr("НаимРегион"), e.attr("ТипРегион")).joinToString(" ")
        }
    }

    private fun regionName(e: RegistryElement) {
        if (e.parent == "СвМНЮЛ") state.regionName = e.text()
    }

    private fun locality(e: RegistryElement) {
        if (e.parent == "СвМНЮЛ") state.locality = state.locality ?: e.attr("Наим")
    }

    private fun municipality(e: RegistryElement) {
        if (e.parent == "СвМНЮЛ") state.locality = e.attr("Наим")
    }

    private fun legacyAddress(e: RegistryElement) { state.regionCode = state.regionCode ?: e.attr("КодРегион") }

    private fun legacyCity(e: RegistryElement) {
        if (e.parent == "АдресРФ") state.locality = state.locality ?: e.attr("НаимГород")
    }

    private fun taxAuthority(e: RegistryElement) {
        if (e.parent != "СвУчетНО") return
        state.taxCode = e.attr("КодНО"); state.taxName = e.attr("НаимНО")
    }
}
