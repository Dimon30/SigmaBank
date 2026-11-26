package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.DossierContract
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.product.ScheduleRow
import java.util.UUID

@Service
class DossierContractQuery(private val contracts: ContractRepository, private val json: Jsonb) {
    fun read(id: UUID): DossierContract? {
        val contract = contracts.findByApplication(id)
        return contract?.let {
                DossierContract(it.number, it.signedAt, it.signatureId, it.documentHash, it.disbursedAt, it.loanAccount,
                    json.readList(it.schedule, ScheduleRow::class.java))
            }
    }
}
