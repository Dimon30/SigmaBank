package ru.smartcredit.api.contract.signing

import ru.smartcredit.api.application.ClientApplicationVisibility
import org.springframework.stereotype.Component
import ru.smartcredit.api.runtime.*
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.contract.ContractClients

@Component
internal class SigningJobHandler(private val jobs: BackgroundJobs, private val json: Jsonb,
    private val visibility: ClientApplicationVisibility, private val clients: ContractClients, private val commit: SigningCommit, private val contracts: ru.smartcredit.api.contract.ContractRepository) : BackgroundHandler {
    override val kind="SIGN"
    override val role="credit"
    override fun execute(job: BackgroundJob) {
        val prepared=json.read(job.payload,PreparedSigning::class.java)
        if (contracts.findByApplication(prepared.application.id)?.signedAt != null) { jobs.complete(job); return }
        visibility.requireVisible(prepared.user, prepared.application.id)
        val signature=clients.sign(prepared.document.hash,prepared.document.title,prepared.borrowerInn,prepared.signer)
        jobs.complete(job) { commit.commit(prepared,signature,"sign-job:${job.id}") }
    }
}
