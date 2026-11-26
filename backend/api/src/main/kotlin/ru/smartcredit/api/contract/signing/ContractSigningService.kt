package ru.smartcredit.api.contract.signing

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.contract.ContractClients
import ru.smartcredit.api.integration.SourceUnavailableException
import java.util.UUID

/** Внешняя ПЭП выполняется до общей транзакции записи договора, перехода и задачи. */
@Service
class ContractSigningService internal constructor(private val preparation: SigningPreparation, private val clients: ContractClients,
    private val commit: SigningCommit) {
    fun sign(user: CurrentUser, applicationId: UUID, password: String, idempotencyKey: String) {
        val prepared = preparation.prepare(user, applicationId, password) ?: return
        val signature = try {
            clients.sign(prepared.document.hash, prepared.document.title, prepared.borrowerInn, prepared.signer)
        } catch (e: SourceUnavailableException) {
            throw ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ESIGN_UNAVAILABLE", "Сервис подписания временно недоступен — попробуйте через минуту")
        }
        commit.commit(prepared, signature, idempotencyKey)
    }
}
