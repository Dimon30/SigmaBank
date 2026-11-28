package ru.smartcredit.api.salesagent.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.salesagent.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/sales-agent")
@Tag(name = "sales-grants")
class ClientSalesGrantController(private val grants: ClientSalesGrants) {
    @GetMapping
    @Operation(operationId = "getSalesGrant", summary = "Проверить доступ агента продаж к заявке")
    fun get(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = grants.get(CurrentUser.from(jwt), id)

    @PostMapping
    @Operation(operationId = "grantSalesAccess", summary = "Предоставить доступ к черновику по логину агента")
    fun grant(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: GrantAgentRequest) =
        grants.grant(CurrentUser.from(jwt), id, request.login)

    @DeleteMapping
    @Operation(operationId = "revokeSalesAccess", summary = "Отозвать доступ к заявке")
    fun revoke(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = grants.revoke(CurrentUser.from(jwt), id)

    @PostMapping("/return")
    @Operation(operationId = "returnSalesDraft", summary = "Вернуть проверяемый черновик агенту с комментарием")
    fun returnDraft(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: ReturnDraftRequest) =
        grants.returnDraft(CurrentUser.from(jwt), id, request)
}

@RestController
@RequestMapping("/api/v1/sales")
@Tag(name = "sales-agents")
class SalesAgentController(private val sales: SalesPortfolio, private val drafts: SalesAgentDrafts) {
    @GetMapping("/portfolio")
    @Operation(operationId = "salesPortfolio", summary = "Просмотреть доступные заявки")
    fun portfolio(@AuthenticationPrincipal jwt: Jwt) = sales.portfolio(CurrentUser.from(jwt))

    @PatchMapping("/applications/{id}/draft")
    @Operation(operationId = "updateSalesDraft", summary = "Изменить сумму, срок или описание цели в черновике")
    fun update(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody patch: SalesDraftPatch) =
        drafts.update(CurrentUser.from(jwt), id, patch)

    @PostMapping("/applications/{id}/handoff")
    @Operation(operationId = "handoffSalesDraft", summary = "Передать подготовленную версию клиенту")
    fun handoff(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: HandoffRequest) =
        drafts.handoff(CurrentUser.from(jwt), id, request.version)
}
