package ru.smartcredit.api.document.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.AccountingClient
import ru.smartcredit.api.document.DemoDocument
import ru.smartcredit.api.document.DocumentEvidencePolicy
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.FileType
import ru.smartcredit.api.document.query.*
import ru.smartcredit.api.document.usecase.DocumentDeletionService
import ru.smartcredit.api.document.usecase.DocumentService
import java.nio.charset.StandardCharsets
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/documents")
@Tag(name = "client-documents")
class ClientDocumentDeleteController(private val service: DocumentDeletionService) {
    @DeleteMapping("/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить документ (пока заявка — черновик или ждёт ответа на запрос банка)")
    fun delete(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        service.delete(CurrentUser.from(jwt), id, documentId)
}
