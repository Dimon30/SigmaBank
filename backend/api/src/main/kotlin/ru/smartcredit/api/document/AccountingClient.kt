package ru.smartcredit.api.document

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.integration.IntegrationHttp

/**
 * Документы из бухгалтерии клиента — смоделированы в integration-mocks (демо-режим): клиент скачивает
 * свою декларацию или отчётность и прикладывает её к заявке, как сделал бы с файлом из учётной программы.
 */
@Component
class AccountingClient(private val http: IntegrationHttp) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun list(inn: String): List<DemoDocument> = try {
        http.client.get().uri("/accounting/v1/documents?inn={inn}", inn).retrieve()
            .body(Array<DemoDocument>::class.java)?.toList().orEmpty()
    } catch (e: Exception) {
        log.warn("Бухгалтерия (симулятор) недоступна: {}", e.message)
        emptyList()
    }

    fun download(inn: String, form: String, format: String): ByteArray =
        http.client.get().uri("/accounting/v1/documents/{form}?inn={inn}&format={format}", form, inn, format).retrieve()
            .onStatus(HttpStatusCode::isError) { _, r ->
                throw NotFoundException(if (r.statusCode.value() == 404) "Такого документа нет" else "Бухгалтерия недоступна")
            }
            .body(ByteArray::class.java) ?: throw NotFoundException("Такого документа нет")
}
