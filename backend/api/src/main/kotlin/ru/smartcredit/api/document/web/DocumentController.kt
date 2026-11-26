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
import ru.smartcredit.api.document.query.DocumentQueryService
import ru.smartcredit.api.document.usecase.DocumentService
import java.nio.charset.StandardCharsets
import java.util.UUID

@RestController
@RequestMapping("/api/v1/client/applications/{id}/documents")
@Tag(name = "client-documents", description = "Документы клиента: загрузка, распознавание, сверка")
class ClientDocumentController(private val service: DocumentService, private val queries: DocumentQueryService) {

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Загрузить документ (PDF, PNG, JPEG до 10 МБ): распознаётся сразу, показатели сверяются с заявкой")
    fun upload(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestPart("file") file: MultipartFile): DocumentView =
        service.upload(CurrentUser.from(jwt), id, file.originalFilename, file.bytes)

    @GetMapping
    @Operation(summary = "Документы заявки со сверкой")
    fun list(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = queries.list(CurrentUser.from(jwt), id)

    @GetMapping("/{documentId}/file")
    @Operation(summary = "Скачать файл документа")
    fun file(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        download(queries.file(CurrentUser.from(jwt), id, documentId))

    @DeleteMapping("/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить документ (пока заявка — черновик или ждёт ответа на запрос банка)")
    fun delete(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        service.delete(CurrentUser.from(jwt), id, documentId)
}

@RestController
@RequestMapping("/api/v1/bank/applications/{id}/documents")
@Tag(name = "bank", description = "Рабочее место сотрудника банка")
class BankDocumentController(private val queries: DocumentQueryService) {

    @GetMapping("/{documentId}/file")
    @Operation(summary = "Скачать файл документа клиента")
    fun file(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        download(queries.file(CurrentUser.from(jwt), id, documentId))
}

@RestController
@RequestMapping("/api/v1/client/demo-documents")
@Tag(name = "client-documents", description = "Документы клиента: загрузка, распознавание, сверка")
class DemoDocumentController(
    private val accounting: AccountingClient,
    private val companies: CompanyRepository,
    private val props: AppProperties,
) {

    @GetMapping
    @Operation(summary = "Документы из бухгалтерии клиента для проверки загрузки (только в демо-режиме)")
    fun list(@AuthenticationPrincipal jwt: Jwt): List<DemoDocument> {
        if (!props.demoMode) return emptyList()
        return accounting.list(innOf(jwt))
    }

    @GetMapping("/{form}")
    @Operation(summary = "Скачать документ из бухгалтерии клиента: format=pdf — файл, format=png — скан (только в демо-режиме)")
    fun download(@AuthenticationPrincipal jwt: Jwt, @PathVariable form: String, @RequestParam(defaultValue = "pdf") format: String): ResponseEntity<ByteArray> {
        if (!props.demoMode) throw NotFoundException("Документ не найден")
        if (format !in setOf("pdf", "png")) throw BadRequestException("BAD_FORMAT", "Формат: pdf или png")
        val inn = innOf(jwt)
        val bytes = accounting.download(inn, form, format)
        val type = if (format == "pdf") FileType.PDF else FileType.PNG
        val name = when (form) {
            "USN_DECLARATION" -> "Декларация УСН ${DocumentEvidencePolicy.latestYear()} ($inn)"
            else -> "Отчёт о финансовых результатах ${DocumentEvidencePolicy.latestYear()} ($inn)"
        } + (if (format == "png") " — скан" else "") + ".${type.extension}"
        return download(DocumentFile(name, type.contentType, bytes))
    }

    private fun innOf(jwt: Jwt): String {
        val user = CurrentUser.from(jwt)
        return companies.findById(user.requireCompany())?.inn ?: throw NotFoundException("Компания не найдена")
    }
}

private fun download(file: DocumentFile): ResponseEntity<ByteArray> = ResponseEntity.ok()
    .contentType(MediaType.parseMediaType(file.contentType))
    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName, StandardCharsets.UTF_8).build().toString())
    .body(file.bytes)
