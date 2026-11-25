package ru.smartcredit.fns

/** Адреса в форматах муниципального образования и старого АдресРФ, реквизиты инспекции. */
internal object RegistryAddressElements {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "Регион" to ::region, "НаимРегион" to ::regionName, "НаселенПункт" to ::locality,
        "ГородСелПоселен" to ::municipality, "АдресРФ" to ::legacyAddress, "Город" to ::legacyCity,
        "СвНО" to ::taxAuthority,
    )

    private fun region(e: RegistryElement, s: RegistryReadState) {
        when (e.parent) {
            "СвМНЮЛ" -> s.regionCode = e.text()
            "АдресРФ" -> s.regionName = s.regionName ?: listOfNotNull(e.attr("НаимРегион"), e.attr("ТипРегион")).joinToString(" ")
        }
    }

    private fun regionName(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СвМНЮЛ") s.regionName = e.text()
    }

    private fun locality(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СвМНЮЛ") s.locality = s.locality ?: e.attr("Наим")
    }

    private fun municipality(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СвМНЮЛ") s.locality = e.attr("Наим")
    }

    private fun legacyAddress(e: RegistryElement, s: RegistryReadState) { s.regionCode = s.regionCode ?: e.attr("КодРегион") }

    private fun legacyCity(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "АдресРФ") s.locality = s.locality ?: e.attr("НаимГород")
    }

    private fun taxAuthority(e: RegistryElement, s: RegistryReadState) {
        if (e.parent != "СвУчетНО") return
        s.taxCode = e.attr("КодНО"); s.taxName = e.attr("НаимНО")
    }
}
