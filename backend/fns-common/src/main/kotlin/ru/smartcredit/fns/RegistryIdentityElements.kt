package ru.smartcredit.fns

/** Реквизиты, наименования и состояние юридического лица или ИП. */
internal class RegistryIdentityElements(private val state: RegistryReadState) {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвЮЛ" to ::company, "СвИП" to ::entrepreneur, "СвНаимЮЛ" to ::companyName,
        "СвНаимЮЛСокр" to ::shortName, "СвСтатус" to ::status, "СвПрекрЮЛ" to ::terminated,
        "СвПрекращ" to ::terminated, "СпПрекрЮЛ" to ::terminationReason,
    )

    private fun company(e: RegistryElement) {
        state.kind = EntityKind.UL
        state.ogrn = e.attr("ОГРН"); state.inn = e.attr("ИНН"); state.kpp = e.attr("КПП")
        state.registeredAt = e.date("ДатаОГРН"); state.extractDate = e.date("ДатаВып")
    }

    private fun entrepreneur(e: RegistryElement) {
        state.kind = EntityKind.IP
        state.ogrn = e.attr("ОГРНИП"); state.inn = e.attr("ИННФЛ")
        state.registeredAt = e.date("ДатаОГРНИП"); state.extractDate = e.date("ДатаВып")
    }

    private fun companyName(e: RegistryElement) {
        if (e.parent == "СвЮЛ") state.fullName = e.attr("НаимЮЛПолн")
    }

    private fun shortName(e: RegistryElement) { state.shortName = e.attr("НаимСокр") }

    private fun status(e: RegistryElement) {
        if (e.parent != "СвСтатус") return
        state.statusText = e.attr("НаимСтатусЮЛ")
        if (state.status == EntityStatus.ACTIVE) state.status = EntityStatus.LIQUIDATING
    }

    private fun terminated(e: RegistryElement) { state.status = EntityStatus.TERMINATED }
    private fun terminationReason(e: RegistryElement) { state.statusText = e.attr("НаимСпПрекрЮЛ") }
}
