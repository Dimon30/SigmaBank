package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.product.ScheduleRow
import java.util.UUID

/** Подпись, реквизиты выдачи и график договора в кабинете клиента. */
@Service
class ApplicationContractQuery(private val contracts: ContractRepository, private val json: Jsonb) {
    fun view(id: UUID): ContractView? {
        return contracts.findByApplication(id)?.let {
            ContractView(it.number, it.signedAt, it.signatureId, "Простая электронная подпись (63-ФЗ, ст. 9)", it.documentHash,
                it.disbursedAt, it.loanAccount, it.settlementAccount, json.readList(it.schedule, ScheduleRow::class.java))
        }
    }
}
