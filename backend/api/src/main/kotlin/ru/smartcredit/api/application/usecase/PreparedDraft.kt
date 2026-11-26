package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.Application

internal data class PreparedDraft(val application: Application, val productCode: String?)
