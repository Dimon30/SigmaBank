package ru.smartcredit.api.document.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.query.*
import ru.smartcredit.api.document.usecase.DocumentService
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/documents")
@Tag(name = "client-documents")
class ClientDocumentUploadController(private val service: DocumentService, private val runtime: ru.smartcredit.api.runtime.RuntimeRole) {
    @io.swagger.v3.oas.annotations.responses.ApiResponses(value = [io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201"), io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202")])
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @Operation(summary = "Загрузить документ (PDF, PNG, JPEG до 10 МБ): асинхронная обработка, показатели сверяются с заявкой")
    fun upload(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestPart("file") file: MultipartFile): org.springframework.http.ResponseEntity<DocumentView> =
        org.springframework.http.ResponseEntity.status(if (runtime.asynchronous) HttpStatus.ACCEPTED else HttpStatus.CREATED)
            .body(service.upload(CurrentUser.from(jwt), id, file.originalFilename, file.bytes))

}
