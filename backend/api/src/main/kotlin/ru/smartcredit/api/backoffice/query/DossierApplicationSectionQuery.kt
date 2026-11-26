package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.DossierActionPolicy
import ru.smartcredit.api.backoffice.DossierApplicationSection

@Component
class DossierApplicationSectionQuery(private val application: DossierApplicationQuery, private val actions: DossierActionPolicy) {
    fun read(app: Application, user: CurrentUser): DossierApplicationSection =
        DossierApplicationSection(application.read(app), actions.actions(app, user))
}
