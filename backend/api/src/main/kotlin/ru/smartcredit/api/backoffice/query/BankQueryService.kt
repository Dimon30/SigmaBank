package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.QueueGroup
import ru.smartcredit.api.backoffice.QueueResponse
import java.util.UUID

/** Публичный вход чтения рабочего места: очередь и досье имеют отдельные проекции. */
@Service
class BankQueryService(private val queue: BankQueueQueryService, private val dossiers: BankDossierQueryService) {
    fun queue(group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser): QueueResponse = queue.queue(group, mine, query, user)
    fun dossier(user: CurrentUser, id: UUID): Dossier = dossiers.dossier(user, id)
}
