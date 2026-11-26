package ru.smartcredit.fns

/** Руководитель, предприниматель и учредители; накопленные данные учредителя закрываются вместе с тегом. */
internal class RegistryPersonElements(private val state: RegistryReadState) {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвФЛ" to ::person, "СвДолжн" to ::position, "ФИОРус" to ::russianName, "НаимИННЮЛ" to ::companyFounder,
    )

    private fun person(e: RegistryElement) {
        when (e.parent) {
            "СведДолжнФЛ" -> if (state.head == null) state.head = e.person()
            "СвИП" -> state.gender = e.attr("Пол")?.toIntOrNull()
            "УчрФЛ" -> state.founderName = e.person().full
        }
    }

    private fun position(e: RegistryElement) {
        if (e.parent == "СведДолжнФЛ" && state.headTitle == null) state.headTitle = e.attr("НаимДолжн")
    }

    private fun russianName(e: RegistryElement) {
        if (e.parent == "СвФЛ") state.head = e.person()
    }

    private fun companyFounder(e: RegistryElement) {
        if (e.parent != "УчрЮЛРос") return
        state.founderName = e.attr("НаимЮЛПолн"); state.founderInn = e.attr("ИНН")
    }

    fun end(path: ArrayDeque<String>) {
        if (path.last() != "УчрФЛ" && path.last() != "УчрЮЛРос") return
        state.founderName?.let { state.founders += Founder(it, state.founderInn, state.founderShare, state.founderNominal) }
        state.founderName = null; state.founderInn = null; state.founderShare = null; state.founderNominal = null
    }
}
