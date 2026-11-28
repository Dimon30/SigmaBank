package ru.smartcredit.api.contract.signing

import ru.smartcredit.api.application.ClientApplicationVisibility
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.contract.Contract
import ru.smartcredit.api.contract.ContractSigned
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.contract.SignatureData
import java.util.UUID

internal data class SignedContractRecord(val prepared: PreparedSigning, val application: Application, val signature: SignatureData)

@Component
internal class SignedContractStore(private val contracts: ContractRepository) {
    fun save(record: SignedContractRecord) {
        val prepared = record.prepared
        contracts.insertSigned(Contract(UUID.randomUUID(), record.application.id, prepared.offerId, prepared.document.number,
            prepared.document.hash, record.signature.signatureId, record.signature.signedAt, null, null, null, null, "[]"))
    }
}

@Component
internal class SignedContractTransition(private val transitions: ApplicationTransitions) {
    fun apply(record: SignedContractRecord) {
        val prepared = record.prepared
        transitions.transition(record.application, ApplicationStatus.SIGNED, ActorType.CLIENT, prepared.user, EventTypes.CONTRACT_SIGNED,
            mapOf("contractNumber" to prepared.document.number, "signatureId" to record.signature.signatureId,
                "documentHash" to prepared.document.hash))
    }
}

@Component
internal class SigningCommit(private val idempotency: Idempotency, private val applications: ApplicationRepository,
    private val store: SignedContractStore, private val transition: SignedContractTransition,
    private val events: ApplicationEventPublisher, private val queue: ApplicationProcessQueue,
    private val visibility: ClientApplicationVisibility, private val tx: TransactionTemplate) {
    fun commit(prepared: PreparedSigning, signature: SignatureData, key: String) = tx.executeWithoutResult {
        visibility.requireVisible(prepared.user, prepared.application.id)
        if (!idempotency.claim(prepared.user.id, key, "sign:${prepared.application.id}")) return@executeWithoutResult
        val record = SignedContractRecord(prepared, applications.findById(prepared.application.id)!!, signature)
        store.save(record)
        transition.apply(record)
        events.publishEvent(ContractSigned(record.application.id))
        queue.enqueueDisbursement(prepared.application.id)
    }
}
