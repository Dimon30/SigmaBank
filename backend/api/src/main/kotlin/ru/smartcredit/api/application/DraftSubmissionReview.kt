package ru.smartcredit.api.application

import ru.smartcredit.api.auth.CurrentUser

/** Дополнительная проверка версии и права подтверждения перед переходом DRAFT → SUBMITTED. */
fun interface DraftSubmissionReview {
    fun check(user: CurrentUser, app: Application, expectedVersion: Long?)
}
