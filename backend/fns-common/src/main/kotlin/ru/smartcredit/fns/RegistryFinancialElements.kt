package ru.smartcredit.fns

/** Капитал, доли учредителей и виды деятельности. */
internal object RegistryFinancialElements {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвУстКап" to ::capital, "ДоляУстКап" to ::founderNominal, "Процент" to ::founderShare,
        "СвОКВЭДОсн" to ::mainActivity, "СвОКВЭДДоп" to ::extraActivity,
    )

    private fun capital(e: RegistryElement, s: RegistryReadState) { s.capital = e.attr("СумКап")?.toBigDecimalOrNull() }
    private fun founderNominal(e: RegistryElement, s: RegistryReadState) { s.founderNominal = e.attr("НоминСтоим")?.toBigDecimalOrNull() }

    private fun founderShare(e: RegistryElement, s: RegistryReadState) {
        if (e.parent == "РазмерДоли") s.founderShare = e.text().toBigDecimalOrNull()
    }

    private fun mainActivity(e: RegistryElement, s: RegistryReadState) {
        s.main = Activity(e.attr("КодОКВЭД").orEmpty(), e.attr("НаимОКВЭД").orEmpty())
    }

    private fun extraActivity(e: RegistryElement, s: RegistryReadState) {
        s.extra += Activity(e.attr("КодОКВЭД").orEmpty(), e.attr("НаимОКВЭД").orEmpty())
    }
}
