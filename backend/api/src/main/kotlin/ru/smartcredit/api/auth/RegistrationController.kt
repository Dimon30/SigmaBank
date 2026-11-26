package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class RegistrationController(private val registration: RegistrationService) {
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Регистрация представителя компании: сведения о компании подтягиваются из ЕГРЮЛ/ЕГРИП, сразу выдаётся токен", security = [])
    fun register(@RequestBody request: RegistrationRequest) = registration.register(request)}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class RegistrationLookupController(private val registration: RegistrationLookup) {
    @GetMapping("/registration/company")
    @Operation(summary = "Компания по ИНН из ЕГРЮЛ/ЕГРИП — для подтверждения перед регистрацией", security = [])
    fun company(@RequestParam inn: String) = registration.lookup(inn)

}
