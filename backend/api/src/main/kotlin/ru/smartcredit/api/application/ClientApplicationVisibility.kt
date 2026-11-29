package ru.smartcredit.api.application

import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Общая область видимости клиентских заявок для команд, выборок и доставки событий. */
interface ClientApplicationVisibility {
    fun listVisible(user: CurrentUser): List<Application>
    fun visibleIds(user: CurrentUser, appIds: Collection<UUID>): Set<UUID>
    fun canRead(user: CurrentUser, application: Application): Boolean
    fun requireVisible(user: CurrentUser, id: UUID)
    fun requireForSubmission(user: CurrentUser, id: UUID)
}
