package ru.smartcredit.api.inperson

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ClientDraftCreation
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.authority.CompanyAuthority
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.checkout.InPersonOrderCheckout
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.registry.CompanyRegistry
import ru.smartcredit.api.salesagent.AcceptedReferral
import ru.smartcredit.api.salesagent.DirectReferralAttribution
import ru.smartcredit.fns.EntityStatus
import java.util.UUID

@Service
class InPersonDrafts internal constructor(
    private val repository: InPersonDraftRepository,
    private val products: ProductService,
    private val orderCheckout: InPersonOrderCheckout,
    private val attribution: DirectReferralAttribution,
    private val companies: CompanyRepository,
    private val authority: CompanyAuthority,
    private val applications: ClientDraftCreation,
    private val registry: CompanyRegistry,
    private val tx: TransactionTemplate,
) {
    fun create(agent: CurrentUser, requestId: UUID, request: InPersonDraftRequest): InPersonDraftView {
        attribution.requireAgent(agent)
        val r = request.copy(inn = CompanyRegistry.checkedInn(request.inn),
            description = request.description?.trim()?.takeIf { it.isNotEmpty() },
            purchaseOrder = request.purchaseOrder?.let { it.copy(item = it.item.trim()) })
        if (r.purchaseOrder != null && r.purchaseOrder.items.isEmpty() && r.passportChecked)
            throw BadRequestException("UNEXPECTED_PASSPORT_CHECK", "Для заказа закупщика отметка о сверке паспорта не применяется")
        if (r.purchaseOrder == null && !r.passportChecked)
            throw BadRequestException("PASSPORT_CHECK_REQUIRED", "Подтвердите, что ФИО из реестра совпадает с ФИО в паспорте клиента")
        repository.byRequest(agent.id, requestId)?.let { return sameRequest(it, r) }
        val p = products.find(r.productCode)
        if (r.purpose !in p.purposes) throw BadRequestException("BAD_PURPOSE", "Цель не подходит выбранному продукту")
        if (r.amount !in p.minAmount..p.maxAmount || r.amount.stripTrailingZeros().scale() > 2)
            throw BadRequestException("BAD_AMOUNT", "Проверьте сумму кредита для этого продукта")
        if (r.termMonths !in p.minTermMonths..p.maxTermMonths) throw BadRequestException("BAD_TERM", "Проверьте срок кредита")
        if ((r.description?.length ?: 0) > 1000) throw BadRequestException("BAD_DESCRIPTION", "Описание должно быть не длиннее 1000 символов")
        r.purchaseOrder?.validate(r.amount)
        val detailed = r.purchaseOrder?.takeIf { it.items.isNotEmpty() }
        val confirmed = if (detailed == null) r else {
            if (r.productCode != "INVESTMENT" || r.purpose != Purpose.EQUIPMENT)
                throw BadRequestException("BAD_ORDER_PRODUCT", "Для комплектации оборудования выберите инвестиционный кредит на покупку оборудования")
            r.copy(purchaseOrder = detailed.copy(items = orderCheckout.catalogSnapshot(detailed.items, detailed.price)))
        }
        val extract = registry.recentExtract(r.inn)
        if (extract.status != EntityStatus.ACTIVE)
            throw UnprocessableException("COMPANY_NOT_ACTIVE", "По данным реестра организация или ИП не действует")
        if (r.passportChecked && extract.head.forPassportComparison() == null)
            throw UnprocessableException("REPRESENTATIVE_NAME_MISSING", "В реестре нет ФИО для сравнения с паспортом клиента")
        return checkNotNull(tx.execute {
            sameRequest(repository.insert(agent.id, requestId, confirmed, attribution.terms(agent)), confirmed)
        })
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
        record.view.purchaseOrder?.let {
            orderCheckout.attach(id, record.view.agentName, it.snapshotLines(), it.ownContribution)
        }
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
