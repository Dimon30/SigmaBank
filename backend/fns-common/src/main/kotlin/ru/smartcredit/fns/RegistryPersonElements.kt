package ru.smartcredit.fns

/** Руководитель, предприниматель и учредители; накопленные данные учредителя закрываются вместе с тегом. */
internal object RegistryPersonElements {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвФЛ" to ::person, "СвДолжн" to ::position, "ФИОРус" to ::russianName, "НаимИННЮЛ" to ::companyFounder,
    )

    private fun person(e: RegistryElement, s: RegistryReadState) {
        when (e.parent) {
            "СведДолжнФЛ" -> if (s.head == null) s.head = e.person()
            "СвИП" -> s.gender = e.attr("Пол")?.toIntOrNull()
            "УчрФЛ" -> s.founderName = e.person().full
        }
    }

    private fun position(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СведДолжнФЛ" && s.headTitle == null) s.headTitle = e.attr("НаимДолжн")
    }

    private fun russianName(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СвФЛ") s.head = e.person()
    }

    private fun companyFounder(e: RegistryElement, s: RegistryReadState) {
        if (e.parent != "УчрЮЛРос") return
        s.founderName = e.attr("НаимЮЛПолн"); s.founderInn = e.attr("ИНН")
    }

    fun end(path: ArrayDeque<String>, s: RegistryReadState) {
        if (path.last() != "УчрФЛ" && path.last() != "УчрЮЛРос") return
        s.founderName?.let { s.founders += Founder(it, s.founderInn, s.founderShare, s.founderNominal) }
        s.founderName = null; s.founderInn = null; s.founderShare = null; s.founderNominal = null
    }
}
