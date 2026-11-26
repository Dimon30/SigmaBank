package ru.smartcredit.fns

/** Капитал, доли учредителей и виды деятельности. */
internal class RegistryFinancialElements(private val state: RegistryReadState) {
    val handlers: Map<String, RegistryElementHandler> = mapOf(
        "СвУстКап" to ::capital, "ДоляУстКап" to ::founderNominal, "Процент" to ::founderShare,
        "СвОКВЭДОсн" to ::mainActivity, "СвОКВЭДДоп" to ::extraActivity,
    )

    private fun capital(e: RegistryElement) { state.capital = e.attr("СумКап")?.toBigDecimalOrNull() }
    private fun founderNominal(e: RegistryElement) { state.founderNominal = e.attr("НоминСтоим")?.toBigDecimalOrNull() }

    private fun founderShare(e: RegistryElement) {
        if (e.parent == "РазмерДоли") state.founderShare = e.text().toBigDecimalOrNull()
    }

    private fun mainActivity(e: RegistryElement) {
        state.main = Activity(e.attr("КодОКВЭД").orEmpty(), e.attr("НаимОКВЭД").orEmpty())
    }

    private fun extraActivity(e: RegistryElement) {
        state.extra += Activity(e.attr("КодОКВЭД").orEmpty(), e.attr("НаимОКВЭД").orEmpty())
    }
}
