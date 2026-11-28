package ru.smartcredit.api.contract

import java.util.UUID

/** Договор и переход в SIGNED уже записаны в текущей транзакции. */
data class ContractSigned(val applicationId: UUID)
