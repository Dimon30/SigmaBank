package ru.smartcredit.api.contract.signing

import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.contract.Contract
import ru.smartcredit.api.contract.ContractClients
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.product.ProductRepository

/** Подписание договора: проверка ключа, внешняя ПЭП и атомарная постановка задачи выдачи. */
@Service
class ContractSigningService(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val assessments: CreditDecisionRepository,
    private val contracts: ContractRepository,
    private val clients: ContractClients,
    private val companies: CompanyRepository,
    private val products: ProductRepository,
    private val users: UserRepository,
    private val passwords: PasswordEncoder,
    private val idempotency: Idempotency,
    private val processQueue: ApplicationProcessQueue,
    private val tx: TransactionTemplate,
) {
    fun sign(user: CurrentUser, applicationId: UUID, password: String, idempotencyKey: String) {
        val app = applications.findById(applicationId)?.takeIf { it.companyId == user.companyId } ?: throw NotFoundException("Заявка не найдена")
        if (contracts.findByApplication(app.id)?.signedAt != null) return
        Transitions.check(app.status, ApplicationStatus.SIGNED, ActorType.CLIENT)
        val signer = users.findById(user.id) ?: throw NotFoundException("Пользователь не найден")
        if (!passwords.matches(password, signer.passwordHash)) {
            throw ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "BAD_SIGNATURE_KEY", "Неверный пароль — договор не подписан")
        }
        val offer = assessments.latestOffer(app.id)?.takeIf { it.state == "ACCEPTED" }
            ?: throw ConflictException("NO_ACCEPTED_OFFER", "Сначала примите предложение банка")
        val company = companies.findById(app.companyId)!!
        val number = contracts.nextNumber()
        val document = documentText(number, app, company.displayName, company.inn, offer.amount, offer.termMonths, offer.rate, offer.monthlyPayment)
        val hash = sha256(document)

        // Внешний вызов — вне транзакции: подпись фиксирует хеш документа и подписанта
        val signature = try {
            clients.sign(hash, "Кредитный договор $number", company.inn, signer.fullName)
        } catch (e: SourceUnavailableException) {
            throw ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ESIGN_UNAVAILABLE", "Сервис подписания временно недоступен — попробуйте через минуту")
        }

        tx.executeWithoutResult {
            if (!idempotency.claim(user.id, idempotencyKey, "sign:${app.id}")) return@executeWithoutResult
            val fresh = applications.findById(app.id)!!
            contracts.insertSigned(Contract(UUID.randomUUID(), app.id, offer.id, number, hash, signature.signatureId,
                signature.signedAt, null, null, null, null, "[]"))
            transitions.transition(fresh, ApplicationStatus.SIGNED, ActorType.CLIENT, user, EventTypes.CONTRACT_SIGNED,
                mapOf("contractNumber" to number, "signatureId" to signature.signatureId, "documentHash" to hash))
            processQueue.enqueueDisbursement(app.id)
        }
    }

    private fun documentText(
        number: String, app: Application, borrower: String, inn: String, amount: java.math.BigDecimal, term: Int,
        rate: java.math.BigDecimal, payment: java.math.BigDecimal,
    ): String {
        val product = app.productId?.let(products::findById)?.name ?: "Кредит"
        return """
            КРЕДИТНЫЙ ДОГОВОР № $number (демонстрационный)
            Заёмщик: $borrower, ИНН $inn
            Продукт: $product
            Сумма: ${MoneyFormat.rub(amount)}; срок: $term мес.; ставка: ${rate.stripTrailingZeros().toPlainString()}% годовых
            Ежемесячный платёж: ${MoneyFormat.rub(payment)}; погашение — равными платежами
            Заявка: ${app.number}; дата: ${LocalDate.now()}
            Подписание — простой электронной подписью в кредитном кабинете (Федеральный закон № 63-ФЗ, ст. 9)
        """.trimIndent()
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

}
