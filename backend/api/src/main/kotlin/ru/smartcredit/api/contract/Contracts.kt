package ru.smartcredit.api.contract

import org.springframework.http.HttpStatusCode
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.web.client.ResourceAccessException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.integration.IntegrationHttp
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.product.ScheduleRow
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.Year
import java.util.UUID

data class Contract(
    val id: UUID,
    val applicationId: UUID,
    val offerId: Long,
    val number: String,
    val documentHash: String,
    val signatureId: String?,
    val signedAt: OffsetDateTime?,
    val disbursementId: String?,
    val loanAccount: String?,
    val settlementAccount: String?,
    val disbursedAt: OffsetDateTime?,
    val schedule: String,
)

@Repository
class ContractRepository(private val jdbc: JdbcClient, private val json: Jsonb) {

    fun nextNumber(): String {
        val seq = jdbc.sql("select nextval('contract_number_seq')").query(Long::class.java).single()
        return "КД-${Year.now().value}-${seq.toString().padStart(6, '0')}"
    }

    fun insertSigned(c: Contract) {
        jdbc.sql(
            """
            insert into contracts (id, application_id, offer_id, number, document_hash, signature_id, signed_at)
            values (:id, :app, :offer, :number, :hash, :signature, :signedAt)
            """,
        )
            .param("id", c.id).param("app", c.applicationId).param("offer", c.offerId).param("number", c.number)
            .param("hash", c.documentHash).param("signature", c.signatureId).param("signedAt", c.signedAt)
            .update()
    }

    fun markDisbursed(applicationId: UUID, d: DisbursementData, schedule: List<ScheduleRow>) {
        jdbc.sql(
            """
            update contracts set disbursement_id = :id, loan_account = :loan, settlement_account = :settlement,
                   disbursed_at = :at, schedule = cast(:schedule as jsonb)
            where application_id = :app
            """,
        )
            .param("app", applicationId).param("id", d.disbursementId).param("loan", d.loanAccount)
            .param("settlement", d.settlementAccount).param("at", d.disbursedAt).param("schedule", json.write(schedule))
            .update()
    }

    fun findByApplication(applicationId: UUID): Contract? =
        jdbc.sql("select * from contracts where application_id = :app").param("app", applicationId).query { rs, _ ->
            Contract(
                rs.getObject("id", UUID::class.java), rs.getObject("application_id", UUID::class.java), rs.getLong("offer_id"),
                rs.getString("number"), rs.getString("document_hash"), rs.getString("signature_id"),
                rs.getObject("signed_at", OffsetDateTime::class.java), rs.getString("disbursement_id"),
                rs.getString("loan_account"), rs.getString("settlement_account"),
                rs.getObject("disbursed_at", OffsetDateTime::class.java), rs.getString("schedule"),
            )
        }.optional().orElse(null)
}

data class SignatureData(val signatureId: String, val method: String, val documentHash: String, val signedAt: OffsetDateTime)

data class DisbursementData(
    val disbursementId: String,
    val loanAccount: String,
    val settlementAccount: String,
    val amount: BigDecimal,
    val disbursedAt: OffsetDateTime,
)

/** Подписание (ПЭП) и выдача (АБС) — смоделированы в integration-mocks, контракт как у внешних систем. */
@Component
class ContractClients(private val http: IntegrationHttp) {

    fun sign(documentHash: String, documentName: String, signerInn: String, signerName: String): SignatureData = call("ESIGN") {
        val operation=UUID.nameUUIDFromBytes((documentHash+signerInn).toByteArray()).toString()
        lookup("/esign/v1/operations/$operation",SignatureData::class.java)?.let { return@call it }
        http.client.post().uri("/esign/v1/signatures")
            .body(mapOf("documentHash" to documentHash, "documentName" to documentName, "signerInn" to signerInn,
                "signerName" to signerName, "method" to "PEP", "operationId" to operation))
            .retrieve().onStatus(HttpStatusCode::isError) { _, r -> throw SourceUnavailableException("ESIGN", "Подписание: HTTP ${r.statusCode.value()}") }
            .body(SignatureData::class.java)!!
    }

    fun disburse(contractNumber: String, inn: String, amount: BigDecimal, termMonths: Int): DisbursementData = call("ABS") {
        val operation=UUID.nameUUIDFromBytes(contractNumber.toByteArray()).toString()
        lookup("/abs/v1/operations/$operation",DisbursementData::class.java)?.let { return@call it }
        http.client.post().uri("/abs/v1/disbursements")
            .body(mapOf("contractNumber" to contractNumber, "inn" to inn, "amount" to amount, "termMonths" to termMonths, "operationId" to operation))
            .retrieve().onStatus(HttpStatusCode::isError) { _, r -> throw SourceUnavailableException("ABS", "АБС: HTTP ${r.statusCode.value()}") }
            .body(DisbursementData::class.java)!!
    }

    private fun <T : Any> lookup(path: String, type: Class<T>): T? = try {
        http.client.get().uri(path).retrieve().body(type)
    } catch (e: org.springframework.web.client.HttpClientErrorException.NotFound) { null }

    private fun <T> call(source: String, block: () -> T): T = try {
        block()
    } catch (e: ResourceAccessException) {
        throw SourceUnavailableException(source, "$source: нет ответа за отведённое время")
    }
}
