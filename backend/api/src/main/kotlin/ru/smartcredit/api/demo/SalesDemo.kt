package ru.smartcredit.api.demo

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.salesagent.ClientSalesGrants
import ru.smartcredit.api.salesagent.SalesAgentDrafts
import java.util.UUID

@Component
class SalesDemo(
    private val users: UserRepository,
    private val applications: ApplicationService,
    private val grants: ClientSalesGrants,
    private val drafts: SalesAgentDrafts,
) {
    /** Повторный запуск стенда сохраняет состояние портфеля, включая отозванные разрешения. */
    @Transactional
    fun seed(passwordHash: String) {
        val anna = User(UUID.randomUUID(), "demo-agent", passwordHash, Role.SALES_AGENT,
            "Анна Орлова", "Агент по продажам", null, "Подготовка заявок двух компаний и передача клиенту", 51)
        if (!users.insert(anna)) return

        val metal = owner("demo-metal")
        val machine = applications.createDraft(metal, CreateDraftRequest("INVESTMENT", 20000000.toBigDecimal(), 60,
            Purpose.EQUIPMENT, "Покупка станка"))
        grants.grant(metal, machine.id, anna.login)

        val shop = owner("demo-market")
        val stock = applications.createDraft(shop, CreateDraftRequest("EXPRESS", 500000.toBigDecimal(), 12,
            Purpose.WORKING_CAPITAL, "Закупка новой коллекции"))
        val access = grants.grant(shop, stock.id, anna.login)
        drafts.handoff(CurrentUser(anna.id, anna.role, null, anna.fullName), stock.id, access.version)
    }

    private fun owner(login: String): CurrentUser = requireNotNull(users.findByLogin(login)).let {
        CurrentUser(it.id, it.role, it.companyId, it.fullName)
    }
}
