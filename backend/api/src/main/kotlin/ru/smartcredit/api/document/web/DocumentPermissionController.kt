package ru.smartcredit.api.document.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentPermissionService
import java.util.UUID

data class DocumentAccessUpdate(val enabled: Boolean)

@RestController
@RequestMapping("/api/v1/bank")
@Tag(name = "bank-document-access", description = "Отдельные разрешения на оригиналы документов")
class DocumentPermissionController(private val permissions: DocumentPermissionService) {
    @PutMapping("/applications/{id}/documents/access/{analystId}")
    @Operation(summary = "Выдать или отозвать аналитику право на оригиналы назначенной заявки")
    fun analystAccess(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @PathVariable analystId: UUID,
        @RequestBody request: DocumentAccessUpdate,
    ) = permissions.setAnalystAccess(CurrentUser.from(jwt), id, analystId, request.enabled)

    @PutMapping("/companies/{companyId}/documents/access/{headId}")
    @Operation(summary = "Выдать или отозвать руководителю право на оригиналы компании")
    fun headCompanyAccess(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable companyId: UUID,
        @PathVariable headId: UUID,
        @RequestBody request: DocumentAccessUpdate,
    ) = permissions.setHeadCompanyAccess(CurrentUser.from(jwt), companyId, headId, request.enabled)

    @PutMapping("/companies/{companyId}/portfolio/{headId}")
    @Operation(summary = "Добавить или убрать компанию из портфеля руководителя")
    fun headPortfolio(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable companyId: UUID,
        @PathVariable headId: UUID,
        @RequestBody request: DocumentAccessUpdate,
    ) = permissions.setPortfolio(CurrentUser.from(jwt), companyId, headId, request.enabled)
}
