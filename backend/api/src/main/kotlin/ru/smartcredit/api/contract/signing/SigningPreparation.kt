package ru.smartcredit.api.contract.signing

import ru.smartcredit.api.application.ClientApplicationVisibility
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.StoredOffer
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.contract.ContractRepository
import java.util.UUID

internal data class SigningTerms(val offer: StoredOffer, val borrower: String, val inn: String) {
    val offerId: Long get() = offer.id
}
internal data class UnsignedContractDocument(val number: String, val hash: String, val title: String)
internal data class PreparedSigning(val application: Application, val user: CurrentUser, val document: UnsignedContractDocument,
    val signer: String, val borrowerInn: String, val offerId: Long)

@Component
internal class SigningAccess(private val applications: ApplicationRepository, private val contracts: ContractRepository,
    private val visibility: ClientApplicationVisibility) {
    fun load(user: CurrentUser, id: UUID): Application? {
        visibility.requireVisible(user, id)
        val app = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")
        if (contracts.findByApplication(id)?.signedAt != null) return null
        Transitions.check(app.status, ApplicationStatus.SIGNED, ActorType.CLIENT)
        return app
    }
}

@Component
internal class SignerVerification(private val users: UserRepository, private val passwords: PasswordEncoder) {
    fun name(userId: UUID, password: String): String {
        val signer = users.findById(userId) ?: throw NotFoundException("Пользователь не найден")
        if (!passwords.matches(password, signer.passwordHash))
            throw ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "BAD_SIGNATURE_KEY", "Неверный пароль — договор не подписан")
        return signer.fullName
    }
}

@Component
internal class SigningTermsQuery(private val offers: CreditDecisionRepository, private val companies: CompanyRepository) {
    fun read(app: Application): SigningTerms {
        val offer = offers.latestOffer(app.id)?.takeIf { it.state == "ACCEPTED" }
            ?: throw ConflictException("NO_ACCEPTED_OFFER", "Сначала примите предложение банка")
        val company = companies.findById(app.companyId)!!
        return SigningTerms(offer, company.displayName, company.inn)
    }
}

@Component
internal class SigningPreparation(private val access: SigningAccess, private val verification: SignerVerification,
    private val terms: SigningTermsQuery, private val documents: SigningDocumentFactory) {
    fun prepare(user: CurrentUser, id: UUID, password: String): PreparedSigning? {
        val app = access.load(user, id) ?: return null
        val signer = verification.name(user.id, password)
        val terms = terms.read(app)
        return PreparedSigning(app, user, documents.create(app, terms), signer, terms.inn, terms.offerId)
    }
}
