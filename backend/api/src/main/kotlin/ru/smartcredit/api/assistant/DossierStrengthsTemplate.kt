package ru.smartcredit.api.assistant

import ru.smartcredit.api.backoffice.Dossier

internal object DossierStrengthsTemplate {
    fun render(d: Dossier): List<String> {
        val s = d.scoring
        return s?.factors?.filter { it.points > 0 }?.sortedByDescending { it.points }?.take(3)
            ?.map { "${it.title}: ${it.value}" }.orEmpty()
    }

}
