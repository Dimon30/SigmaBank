package ru.smartcredit.mocks.sources

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.server.ResponseStatusException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import ru.smartcredit.mocks.common.SourceBadRequestException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class SignatureRequest(
    val documentHash: String,
    val documentName: String,
    val signerInn: String,
    val signerName: String,
    /** Вид подписи: ПЭП — простая электронная подпись (63-ФЗ, ст. 9). */
    val method: String = "PEP",
    val operationId: String? = null,
)

data class SignatureResponse(
    val signatureId: String,
    val method: String,
    val documentHash: String,
    val signedAt: OffsetDateTime,
)

data class DisbursementRequest(
    val contractNumber: String,
    val inn: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val operationId: String? = null,
)

data class DisbursementResponse(
    val disbursementId: String,
    val loanAccount: String,
    val settlementAccount: String,
    val amount: BigDecimal,
    val disbursedAt: OffsetDateTime,
)

@RestController
@Tag(name = "contracts", description = "Подписание документов и выдача кредита (смоделированы без реальных операций)")
class ContractsController(private val simulation: Simulation, private val journal: OperationJournal) {

    @GetMapping("/esign/v1/operations/{id}")
    fun signature(@PathVariable id: String): SignatureResponse = journal.get("sign",id,SignatureResponse::class.java) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
    @GetMapping("/abs/v1/operations/{id}")
    fun disbursement(@PathVariable id: String): DisbursementResponse = journal.get("disburse",id,DisbursementResponse::class.java) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @PostMapping("/esign/v1/signatures")
    @Operation(summary = "Простая электронная подпись документа: фиксирует хеш документа и подписанта")
    fun sign(@RequestBody request: SignatureRequest): SignatureResponse {
        if (!request.documentHash.matches(Regex("[0-9a-f]{64}"))) {
            throw SourceBadRequestException("BAD_HASH", "Ожидается SHA-256 документа в hex")
        }
        val operation=request.operationId ?: UUID.nameUUIDFromBytes((request.documentHash+request.signerInn).toByteArray()).toString()
        return journal.once("sign",operation,SignatureResponse::class.java) { signOnce(request) }
    }
    private fun signOnce(request: SignatureRequest): SignatureResponse {
        simulation.before(Source.ESIGN, request.signerInn)
        return SignatureResponse(
            signatureId = "PEP-" + UUID.nameUUIDFromBytes((request.documentHash + request.signerInn).toByteArray()).toString().take(18).uppercase(),
            method = request.method,
            documentHash = request.documentHash,
            signedAt = OffsetDateTime.now(),
        )
    }

    @PostMapping("/abs/v1/disbursements")
    @Operation(summary = "АБС: открыть ссудный счёт и зачислить кредит на расчётный счёт клиента")
    fun disburse(@RequestBody request: DisbursementRequest): DisbursementResponse {
        if (request.amount <= BigDecimal.ZERO) throw SourceBadRequestException("BAD_AMOUNT", "Сумма должна быть больше нуля")
        val operation=request.operationId ?: UUID.nameUUIDFromBytes(request.contractNumber.toByteArray()).toString()
        return journal.once("disburse",operation,DisbursementResponse::class.java) { disburseOnce(request) }
    }
    private fun disburseOnce(request: DisbursementRequest): DisbursementResponse {
        simulation.before(Source.ABS, request.inn)
        val seed = UUID.nameUUIDFromBytes(request.contractNumber.toByteArray()).mostSignificantBits.toULong().toString().padStart(20, '0')
        // Синтетические 20-значные номера по структуре плана счетов Банка России (№ 809-П):
        // кредит юрлицу — 452xx, ИП — 454xx; расчётный счёт организации — 40702, ИП — 40802; 810 — рубли
        val ip = request.inn.length == 12
        return DisbursementResponse(
            disbursementId = "DSB-" + seed.take(10),
            loanAccount = (if (ip) "45406810" else "45206810") + seed.take(12),
            settlementAccount = (if (ip) "40802810" else "40702810") + seed.takeLast(12),
            amount = request.amount,
            disbursedAt = OffsetDateTime.now(),
        )
    }
}
