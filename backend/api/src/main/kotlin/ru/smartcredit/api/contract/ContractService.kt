package ru.smartcredit.api.contract

import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationService
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.conveyor.ConveyorProperties
import ru.smartcredit.api.conveyor.Stage
import ru.smartcredit.api.conveyor.TaskRepository
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.ProductRepository
import java.security.MessageDigest
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Оформление: подписание договора простой электронной подписью (63-ФЗ, ст. 9 — ключом служит пароль
 * от кабинета, без SMS) и выдача кредита через АБС с графиком платежей.
 */
@Service
class ContractService(
    private val applications: ApplicationRepository,
    private val applicationService: ApplicationService,
    private val assessments: AssessmentRepository,
    private val contracts: ContractRepository,
    private val clients: ContractClients,
    private val companies: CompanyRepository,
    private val products: ProductRepository,
    private val users: UserRepository,
    private val passwords: PasswordEncoder,
    private val idempotency: Idempotency,
    private val tasks: TaskRepository,
    private val conveyor: ConveyorProperties,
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
            applicationService.transition(fresh, ApplicationStatus.SIGNED, ActorType.CLIENT, user, EventTypes.CONTRACT_SIGNED,
                mapOf("contractNumber" to number, "signatureId" to signature.signatureId, "documentHash" to hash))
            tasks.enqueue(app.id, Stage.DISBURSE, conveyor.stageDelay)
        }
    }

    /** Этап конвейера DISBURSE: выдача в АБС, график платежей, статус «Кредит выдан». */
    fun disburse(app: Application) {
        val contract = contracts.findByApplication(app.id) ?: throw IllegalStateException("Нет договора для выдачи")
        val offer = assessments.latestOffer(app.id)!!
        val company = companies.findById(app.companyId)!!
        val result = clients.disburse(contract.number, company.inn, offer.amount, offer.termMonths)
        val schedule = LoanMath.schedule(offer.amount, offer.rate, offer.termMonths, LocalDate.now())
        tx.executeWithoutResult {
            val fresh = applications.findById(app.id)!!
            if (fresh.status != ApplicationStatus.SIGNED) return@executeWithoutResult
            contracts.markDisbursed(app.id, result, schedule)
            applicationService.transition(fresh, ApplicationStatus.ISSUED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "${CreditPolicy.rub(result.amount)} зачислены на расчётный счёт ${result.settlementAccount}",
                    "loanAccount" to result.loanAccount))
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
            Сумма: ${CreditPolicy.rub(amount)}; срок: $term мес.; ставка: ${rate.stripTrailingZeros().toPlainString()}% годовых
            Ежемесячный платёж: ${CreditPolicy.rub(payment)}; погашение — равными платежами
            Заявка: ${app.number}; дата: ${LocalDate.now()}
            Подписание — простой электронной подписью в кредитном кабинете (Федеральный закон № 63-ФЗ, ст. 9)
        """.trimIndent()
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    fun signedAtOrNull(applicationId: UUID): OffsetDateTime? = contracts.findByApplication(applicationId)?.signedAt
}
