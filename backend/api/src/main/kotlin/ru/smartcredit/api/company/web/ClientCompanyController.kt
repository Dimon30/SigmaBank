package ru.smartcredit.api.company.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.company.CompanyProfileUpdate

@RestController
@RequestMapping("/api/v1/client/company")
@Tag(name = "client-company", description = "Компания клиента: сведения из ЕГРЮЛ/ЕГРИП")
class ClientCompanyController(private val service: CompanyService) {

    @GetMapping
    @Operation(summary = "Сведения о компании (при первом обращении — из ЕГРЮЛ/ЕГРИП)")
    fun get(@AuthenticationPrincipal jwt: Jwt) = service.view(CurrentUser.from(jwt).requireCompany())

    @PutMapping
    @Operation(summary = "Обновить название, контакты и описание своей компании")
    fun update(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: CompanyProfileUpdate) =
        service.updateProfile(CurrentUser.from(jwt).requireCompany(), request)

    @PostMapping("/refresh")
    @Operation(summary = "Обновить сведения из ЕГРЮЛ/ЕГРИП")
    fun refresh(@AuthenticationPrincipal jwt: Jwt) = service.refresh(CurrentUser.from(jwt).requireCompany())
}
