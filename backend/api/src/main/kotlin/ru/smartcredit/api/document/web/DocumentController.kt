package ru.smartcredit.api.document.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.AccountingClient
import ru.smartcredit.api.document.DemoDocument
import ru.smartcredit.api.document.DocumentEvidencePolicy
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.FileType
import ru.smartcredit.api.document.query.*
import ru.smartcredit.api.document.SampleRevenueDocument
import java.nio.charset.StandardCharsets
import java.util.UUID

@RestController
@RequestMapping("/api/v1/bank/applications/{id}/documents")
@Tag(name = "bank", description = "Рабочее место сотрудника банка")
class BankDocumentController(private val queries: DocumentFileQuery) {

    @GetMapping("/{documentId}/file")
    @Operation(summary = "Скачать файл документа клиента")
    fun file(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @PathVariable documentId: UUID) =
        downloadDocument(queries.file(CurrentUser.from(jwt), id, documentId))
}

@RestController
@RequestMapping("/api/v1/client/demo-documents")
@Tag(name = "client-documents", description = "Документы клиента: загрузка, распознавание, сверка")
class DemoDocumentController(
    private val accounting: AccountingClient,
    private val company: DemoDocumentCompany,
    private val props: AppProperties,
    private val samples: SampleRevenueDocument,
) {

    @GetMapping
    @Operation(summary = "Документы из бухгалтерии клиента для проверки загрузки (только в демо-режиме)")
    fun list(@AuthenticationPrincipal jwt: Jwt): List<DemoDocument> {
        if (!props.demoMode) return emptyList()
        return accounting.list(company.innOf(jwt)) + DemoDocument("TEST_REVENUE", "Тестовый файл с выручкой за ${DocumentEvidencePolicy.latestYear()} год", DocumentEvidencePolicy.latestYear(), listOf("pdf"))
    }

    @GetMapping("/{form}")
    @Operation(summary = "Скачать документ из бухгалтерии клиента: format=pdf — файл, format=png — скан (только в демо-режиме)")
    fun download(@AuthenticationPrincipal jwt: Jwt, @PathVariable form: String, @RequestParam(defaultValue = "pdf") format: String): ResponseEntity<ByteArray> {
        if (!props.demoMode) throw NotFoundException("Документ не найден")
        if (form == "TEST_REVENUE") {
            if (format != "pdf") throw BadRequestException("BAD_FORMAT", "Тестовый файл доступен в PDF")
            val current = company.get(jwt)
            return downloadDocument(DocumentFile("Тестовая выручка ${DocumentEvidencePolicy.latestYear()} (${current.inn}).pdf", FileType.PDF.contentType, samples.generate(current)))
        }
        if (format !in setOf("pdf", "png")) throw BadRequestException("BAD_FORMAT", "Формат: pdf или png")
        val inn = company.innOf(jwt)
        val bytes = accounting.download(inn, form, format)
        val type = if (format == "pdf") FileType.PDF else FileType.PNG
        val name = when (form) {
            "USN_DECLARATION" -> "Декларация УСН ${DocumentEvidencePolicy.latestYear()} ($inn)"
            else -> "Отчёт о финансовых результатах ${DocumentEvidencePolicy.latestYear()} ($inn)"
        } + (if (format == "png") " — скан" else "") + ".${type.extension}"
        return downloadDocument(DocumentFile(name, type.contentType, bytes))
    }

}

internal fun downloadDocument(file: DocumentFile): ResponseEntity<ByteArray> = ResponseEntity.ok()
    .contentType(MediaType.parseMediaType(file.contentType))
    .header(HttpHeaders.CACHE_CONTROL, "no-store")
    .header(HttpHeaders.PRAGMA, "no-cache")
    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName, StandardCharsets.UTF_8).build().toString())
    .body(file.bytes)

@org.springframework.stereotype.Component
class DemoDocumentCompany(private val companies: CompanyRepository) {
    fun get(jwt: Jwt) = companies.findById(CurrentUser.from(jwt).requireCompany()) ?: throw NotFoundException("Компания не найдена")
    fun innOf(jwt: Jwt): String {
        val user = CurrentUser.from(jwt)
        return companies.findById(user.requireCompany())?.inn ?: throw NotFoundException("Компания не найдена")
    }
}
