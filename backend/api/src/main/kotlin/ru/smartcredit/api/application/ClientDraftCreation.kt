package ru.smartcredit.api.application

import ru.smartcredit.api.auth.CurrentUser

/** Вызывающий сценарий создаёт черновик и связанные записи внутри общей транзакции. */
fun interface ClientDraftCreation {
    fun createDraft(user: CurrentUser, request: CreateDraftRequest): Application
}
