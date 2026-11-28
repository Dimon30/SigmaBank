package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class RegistrationController(private val applications: RegistrationApplicationService) {
    @PostMapping("/register", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Отправить заявку на подключение кабинета с фото страниц паспорта", security = [])
    fun register(
        @RequestPart("request") request: RegistrationRequest,
        @RequestPart("passportPage2") passportPage2: MultipartFile,
        @RequestPart("passportPage3") passportPage3: MultipartFile,
    ) = applications.submit(request, passportPage2, passportPage3)
}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "auth")
class RegistrationLookupController(private val registration: RegistrationLookup) {
    @GetMapping("/registration/company")
    @Operation(summary = "Компания по ИНН из ЕГРЮЛ/ЕГРИП — для подтверждения перед регистрацией", security = [])
    fun company(@RequestParam inn: String) = registration.lookup(inn)

}
