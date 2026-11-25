package ru.smartcredit.fns

/** Реквизиты, наименования и состояние юридического лица или ИП. */
internal object RegistryIdentityElements {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвЮЛ" to ::company, "СвИП" to ::entrepreneur, "СвНаимЮЛ" to ::companyName,
        "СвНаимЮЛСокр" to ::shortName, "СвСтатус" to ::status, "СвПрекрЮЛ" to ::terminated,
        "СвПрекращ" to ::terminated, "СпПрекрЮЛ" to ::terminationReason,
    )

    private fun company(e: RegistryElement, s: RegistryReadState) {
        s.kind = EntityKind.UL
        s.ogrn = e.attr("ОГРН"); s.inn = e.attr("ИНН"); s.kpp = e.attr("КПП")
        s.registeredAt = e.date("ДатаОГРН"); s.extractDate = e.date("ДатаВып")
    }

    private fun entrepreneur(e: RegistryElement, s: RegistryReadState) {
        s.kind = EntityKind.IP
        s.ogrn = e.attr("ОГРНИП"); s.inn = e.attr("ИННФЛ")
        s.registeredAt = e.date("ДатаОГРНИП"); s.extractDate = e.date("ДатаВып")
    }

    private fun companyName(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "СвЮЛ") s.fullName = e.attr("НаимЮЛПолн")
    }

    private fun shortName(e: RegistryElement, s: RegistryReadState) { s.shortName = e.attr("НаимСокр") }

    private fun status(e: RegistryElement, s: RegistryReadState) {
        if (e.parent != "СвСтатус") return
        s.statusText = e.attr("НаимСтатусЮЛ")
        if (s.status == EntityStatus.ACTIVE) s.status = EntityStatus.LIQUIDATING
    }

    private fun terminated(e: RegistryElement, s: RegistryReadState) { s.status = EntityStatus.TERMINATED }
    private fun terminationReason(e: RegistryElement, s: RegistryReadState) { s.statusText = e.attr("НаимСпПрекрЮЛ") }
}
