package ru.smartcredit.api.document.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.query.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/documents")
@Tag(name = "client-documents")
class ClientDocumentDownloadController(private val queries: DocumentFileQuery) {
    @GetMapping("/{documentId}/file")
    @Operation(summary = "Скачать файл документа")
    fun file(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        downloadDocument(queries.file(CurrentUser.from(jwt), id, documentId))

}
