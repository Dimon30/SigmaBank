package ru.smartcredit.api.integration

import ru.smartcredit.fns.RegistryXmlSchemas
import ru.smartcredit.fns.RegistryXmlReader
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.TaxpayerId
import java.net.http.HttpClient

/** Внешний источник недоступен или ответил ошибкой — повод для ретрая или ручного рассмотрения. */
class SourceUnavailableException(val source: String, message: String) : RuntimeException(message)

/** Источник ответил, но данные не соответствуют формату или запросу. */
open class SourceDataException(val source: String, message: String) : RuntimeException(message)

/** Общая настройка HTTP-клиентов интеграций: таймауты подключения и чтения. */
@Component
class IntegrationHttp(props: AppProperties, builder: RestClient.Builder) {
    val client: RestClient = builder
        .baseUrl(props.integrations.mocksBaseUrl)
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(props.integrations.connectTimeout).build(),
            ).apply { setReadTimeout(props.integrations.readTimeout) },
        )
        .build()
}

/**
 * ЕГРЮЛ/ЕГРИП: выписка по ИНН в XML по формату ФНС.
 * Ответ проверяется по официальной XSD до разбора — на границе интеграции.
 */
@Component
class RegistryClient(private val http: IntegrationHttp, private val liveRegistry: KontragentProRegistryClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun extract(inn: String): RegistryExtract {
        val kind = TaxpayerId.kindOf(inn) ?: throw SourceDataException(SOURCE, "ИНН должен содержать 10 или 12 цифр")
        // 0199 is reserved for synthetic personas in local demo scenarios; all other lookups use real registry data.
        if (!inn.startsWith("0199")) return liveRegistry.extract(inn)
        val xml = try {
            http.client.get().uri { it.path("/egrul/v1/extract").queryParam("inn", inn).build() }
                .retrieve()
                .onStatus({ it.value() == HttpStatus.NOT_FOUND.value() }) { _, _ ->
                    throw RegistryNotFoundException(SOURCE, inn)
                }
                .onStatus(HttpStatusCode::is4xxClientError) { _, response ->
                    throw SourceDataException(SOURCE, "Реестр отклонил запрос: HTTP ${response.statusCode.value()}")
                }
                .onStatus(HttpStatusCode::is5xxServerError) { _, response ->
                    throw SourceUnavailableException(SOURCE, "Реестр недоступен: HTTP ${response.statusCode.value()}")
                }
                .body(ByteArray::class.java)
                ?: throw SourceUnavailableException(SOURCE, "Реестр вернул пустой ответ")
        } catch (e: ResourceAccessException) {
            throw SourceUnavailableException(SOURCE, "Реестр не ответил вовремя")
        }

        val errors = RegistryXmlSchemas.validate(xml, kind)
        if (errors.isNotEmpty()) {
            log.warn("Выписка по ИНН {} не прошла XSD ФНС: {}", inn.take(4) + "******", errors.take(3))
            throw SourceDataException(SOURCE, "Выписка не соответствует формату ФНС")
        }
        return RegistryXmlReader.read(xml)
    }

    companion object {
        const val SOURCE = "EGRUL"
    }
}
