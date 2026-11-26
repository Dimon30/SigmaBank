package ru.smartcredit.api.application

import java.util.UUID

/** Постановка этапов процесса в очередь внутри транзакции вызывающего сценария. */
interface ApplicationProcessQueue {
    fun enqueueCheck(applicationId: UUID)
    fun enqueueDisbursement(applicationId: UUID)
}
