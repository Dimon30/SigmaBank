package ru.smartcredit.api.inperson

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ClientDraftCreation
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.authority.CompanyAuthority
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.salesagent.AcceptedReferral
import ru.smartcredit.api.salesagent.DirectReferralAttribution
import ru.smartcredit.fns.TaxpayerId
import java.util.UUID

@Service
class InPersonDrafts internal constructor(
    private val repository: InPersonDraftRepository,
    private val products: ProductService,
    private val attribution: DirectReferralAttribution,
    private val companies: CompanyRepository,
    private val authority: CompanyAuthority,
    private val applications: ClientDraftCreation,
) {
    @Transactional
    fun create(agent: CurrentUser, requestId: UUID, request: InPersonDraftRequest): InPersonDraftView {
        val terms = attribution.terms(agent)
        val r = request.copy(inn = request.inn.trim(), description = request.description?.trim()?.takeIf { it.isNotEmpty() })
        if (!r.inn.matches(Regex("[0-9]{10}|[0-9]{12}")) || !TaxpayerId.isValid(r.inn))
            throw BadRequestException("BAD_INN", "Проверьте ИНН организации или ИП")
        if (!r.passportChecked) throw BadRequestException("PASSPORT_CHECK_REQUIRED", "Подтвердите очную сверку паспорта")
        repository.byRequest(agent.id, requestId)?.let { return sameRequest(it, r) }
        val p = products.find(r.productCode)
        if (r.purpose !in p.purposes) throw BadRequestException("BAD_PURPOSE", "Цель не подходит выбранному продукту")
        if (r.amount !in p.minAmount..p.maxAmount || r.amount.stripTrailingZeros().scale() > 2)
            throw BadRequestException("BAD_AMOUNT", "Проверьте сумму кредита для этого продукта")
        if (r.termMonths !in p.minTermMonths..p.maxTermMonths) throw BadRequestException("BAD_TERM", "Проверьте срок кредита")
        if ((r.description?.length ?: 0) > 1000) throw BadRequestException("BAD_DESCRIPTION", "Описание должно быть не длиннее 1000 символов")
        return sameRequest(repository.insert(agent.id, requestId, r, terms), r)
    }

    @Transactional(readOnly = true)
    fun forAgent(agent: CurrentUser): List<InPersonDraftView> {
        attribution.requireAgent(agent)
        return repository.byAgent(agent.id)
    }

    @Transactional
    fun forClient(client: CurrentUser): PossibleApplications {
        requireClient(client)
        if (!authority.isConfirmedForUpdate(client)) return PossibleApplications(false, emptyList())
        return PossibleApplications(true, repository.pending(companyInn(client)))
    }

    @Transactional
    fun accept(client: CurrentUser, id: UUID): AcceptedReferral {
        val record = authorizedDraft(client, id)
        record.applicationId?.let { return AcceptedReferral(it) }
        if (record.view.status == InPersonDraftStatus.DECLINED)
            throw ConflictException("DRAFT_DECLINED", "Возможная заявка отклонена")
        val app = applications.createDraft(client, record.applicationTerms())
        attribution.record(id, record.agentId, record.view.agentName, record.view.createdAt, record.terms, client, app)
        return AcceptedReferral(app.id)
    }

    @Transactional
    fun decline(client: CurrentUser, id: UUID) {
        val record = authorizedDraft(client, id)
        if (record.view.status == InPersonDraftStatus.ACCEPTED) throw ConflictException("DRAFT_ALREADY_ACCEPTED", "Черновик уже принят")
        if (record.view.status == InPersonDraftStatus.PENDING) repository.decline(id, client.id)
    }

    private fun sameRequest(record: InPersonDraftRecord, request: InPersonDraftRequest): InPersonDraftView {
        if (!record.matches(request)) throw ConflictException("DRAFT_REQUEST_CHANGED", "По этому запросу уже сохранён другой черновик")
        return record.view
    }

    private fun authorizedDraft(client: CurrentUser, id: UUID): InPersonDraftRecord {
        requireClient(client)
        if (!authority.isConfirmedForUpdate(client)) throw ApiException(HttpStatus.FORBIDDEN, "AUTHORITY_REQUIRED", "Нужно подтверждение полномочий")
        val record = repository.lock(companyInn(client), id)
        if (record.acceptedBy != null && record.acceptedBy != client.id) throw NotFoundException("Возможная заявка недоступна")
        return record
    }

    private fun companyInn(client: CurrentUser) = companies.findById(client.requireCompany())?.inn
        ?: throw NotFoundException("Компания недоступна")

    private fun requireClient(client: CurrentUser) {
        if (client.role != Role.CLIENT) throw ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Требуется вход в кабинет компании")
    }
}
