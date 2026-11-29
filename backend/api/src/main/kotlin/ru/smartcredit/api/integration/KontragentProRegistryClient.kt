package ru.smartcredit.api.integration

import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.TaxpayerId
import tools.jackson.databind.JsonNode
import java.net.http.HttpClient
import java.time.LocalDate

/** Реальные сведения ЕГРЮЛ/ЕГРИП через бесплатный API KontragentPro. */
@Component
class KontragentProRegistryClient(props: AppProperties, builder: RestClient.Builder) {
    private val apiKey = props.integrations.kontragentProApiKey.trim()
    private val http = builder.clone()
        .baseUrl("https://kontragentpro.ru/api/v2")
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(props.integrations.connectTimeout).build(),
            ).apply { setReadTimeout(props.integrations.readTimeout) },
        )
        .build()

    fun extract(inn: String): RegistryExtract {
        val kind = TaxpayerId.kindOf(inn)
            ?: throw SourceDataException(SOURCE, "ИНН должен содержать 10 или 12 цифр")
        if (!TaxpayerId.isValid(inn)) throw SourceDataException(SOURCE, "Некорректные контрольные цифры ИНН")
        if (apiKey.isBlank()) throw SourceUnavailableException(SOURCE, "Ключ бесплатного API KontragentPro не настроен")

        val result = try {
            val path = if (kind == EntityKind.UL) "/companies/{inn}" else "/entrepreneurs/{inn}"
            http.get().uri(path, inn)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $apiKey")
                .retrieve()
                .onStatus({ it.value() == HttpStatus.NOT_FOUND.value() }) { _, _ ->
                    throw RegistryNotFoundException(SOURCE, inn)
                }
                .onStatus(HttpStatusCode::isError) { _, response ->
                    throw SourceUnavailableException(SOURCE, "KontragentPro отклонил запрос: HTTP ${response.statusCode.value()}")
                }
                .body(JsonNode::class.java)
                ?: throw SourceUnavailableException(SOURCE, "KontragentPro вернул пустой ответ")
        } catch (e: RegistryNotFoundException) {
            throw e
        } catch (e: SourceUnavailableException) {
            throw e
        } catch (e: ResourceAccessException) {
            throw SourceUnavailableException(SOURCE, "KontragentPro не ответил вовремя")
        } catch (e: RestClientResponseException) {
            throw SourceUnavailableException(SOURCE, "Ошибка ответа KontragentPro: HTTP ${e.statusCode.value()}")
        } catch (e: RestClientException) {
            throw SourceUnavailableException(SOURCE, "Не удалось получить сведения из KontragentPro")
        }

        return if (kind == EntityKind.UL) companyExtract(inn, result) else entrepreneurExtract(inn, result)
    }

    private fun companyExtract(inn: String, result: JsonNode): RegistryExtract {
        if (result.text("inn") != inn) throw SourceDataException(SOURCE, "Ответ KontragentPro не совпадает с запрошенным ИНН")
        val ogrn = result.text("ogrn") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет ОГРН")
        val name = result.path("name")
        val fullName = name.text("full") ?: name.text("short") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет названия организации")
        val shortName = name.text("short") ?: fullName
        val statusText = result.text("status") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет статуса организации")
        val entityStatus = status(statusText)
        val registrationDate = result.date("registration_date")
            ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет даты регистрации")
        val director = result.path("director")
        val activityCode = result.text("okved")
        val activityName = result.text("okved_name")
        return RegistryExtract(
            kind = EntityKind.UL,
            inn = inn,
            ogrn = ogrn,
            kpp = result.text("kpp"),
            fullName = fullName,
            shortName = shortName,
            registeredAt = registrationDate,
            status = entityStatus,
            statusText = statusTitle(entityStatus),
            regionName = result.path("address").text("full", "value", "text")
                ?: result.text("address", "region"),
            head = companyHead(director, result.path("connections").path("people")),
            headTitle = director.text("position", "title"),
            mainActivity = if (activityCode != null && activityName != null) Activity(activityCode, activityName) else null,
        )
    }

    private fun companyHead(director: JsonNode, people: JsonNode): PersonName? {
        val absent = director.isNull || director.isMissingNode || (director.isObject && director.isEmpty) ||
            (director.isString && director.asString().isBlank())
        if (!absent) {
            val kind = director.text("kind")
            if (kind != null && kind != "individual") return null
            val invalid = director.path("invalid")
            if (!invalid.isMissingNode && (!invalid.isBoolean || invalid.asBoolean())) return null
            if (director.text("inn")?.length == 10) return null
            val name = director.text("fio", "name", "full_name") ?: director.takeIf { it.isString }?.asString()
            return name?.fullPersonName()
        }

        // ФНС «Прозрачный бизнес» указывает руководителя отдельно от учредителей.
        if (!people.isArray) return null
        val head = people.singleOrNull { it.text("role") == "director" } ?: return null
        val invalid = head.path("invalid")
        if (head.text("kind") != "individual" || head.text("inn")?.length == 10) return null
        if (!invalid.isBoolean || invalid.asBoolean()) return null
        return head.text("name")?.fullPersonName()
    }

    private fun entrepreneurExtract(inn: String, result: JsonNode): RegistryExtract {
        if (result.text("inn") != inn) throw SourceDataException(SOURCE, "Ответ KontragentPro не совпадает с запрошенным ИНН")
        val egrip = result.path("egrip")
        if (!result.flag("is_entrepreneur") || !egrip.flag("found")) throw RegistryNotFoundException(SOURCE, inn)
        val ogrn = egrip.text("ogrnip") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет ОГРНИП")
        val fio = result.text("fio") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет ФИО предпринимателя")
        val statusText = egrip.text("status") ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет статуса ИП")
        val entityStatus = status(statusText)
        val registrationDate = egrip.date("registration_date")
            ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет даты регистрации ИП")
        val okved = result.path("msp")
        val activityCode = okved.text("okved")
        return RegistryExtract(
            kind = EntityKind.IP,
            inn = inn,
            ogrn = ogrn,
            fullName = "Индивидуальный предприниматель $fio",
            shortName = "ИП $fio",
            registeredAt = registrationDate,
            status = entityStatus,
            statusText = statusTitle(entityStatus),
            head = fio.personName(),
            headTitle = "Индивидуальный предприниматель",
            mainActivity = if (activityCode != null) Activity(activityCode, okved.text("okved_name") ?: "Основной вид деятельности") else null,
        )
    }

    private fun JsonNode.flag(name: String): Boolean = path(name).takeIf { it.isBoolean }?.asBoolean()
        ?: throw SourceDataException(SOURCE, "В ответе KontragentPro нет признака $name")

    private fun status(value: String): EntityStatus = when (value.trim().lowercase()) {
        "active", "действующее", "действует" -> EntityStatus.ACTIVE
        "liquidating", "в процессе ликвидации", "в состоянии реорганизации" -> EntityStatus.LIQUIDATING
        "terminated", "liquidated", "inactive", "ликвидировано", "ликвидирована", "недействующее",
        "прекратил деятельность", "прекратила деятельность" -> EntityStatus.TERMINATED
        else -> throw SourceDataException(SOURCE, "Статус из ответа KontragentPro не распознан")
    }

    private fun statusTitle(value: EntityStatus): String = when (value) {
        EntityStatus.ACTIVE -> "Действующая"
        EntityStatus.LIQUIDATING -> "В процессе ликвидации"
        EntityStatus.TERMINATED -> "Прекратила деятельность"
    }

    private fun JsonNode.text(vararg names: String): String? = names.asSequence()
        .map { path(it) }
        .filter { it.isString }
        .map { it.asString().trim() }
        .firstOrNull(String::isNotBlank)

    private fun JsonNode.date(name: String): LocalDate? = text(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun String.fullPersonName(): PersonName? {
        val words = trim().split(WHITESPACE)
        if (words.any { !NAME_PART.matches(it) || it.length == 1 }) return null
        return personName()
    }

    private fun String.personName(): PersonName? {
        val parts = trim().split(WHITESPACE, limit = 3)
        if (parts.size < 2) return null
        return PersonName(parts[0], parts[1], parts.getOrNull(2))
    }

    companion object {
        const val SOURCE = "KONTRAGENTPRO"
        private val WHITESPACE = Regex("\\s+")
        private val NAME_PART = Regex("""\p{L}[\p{L}\p{M}]*(?:[-'’]\p{L}[\p{L}\p{M}]*)*""")
    }
}

class RegistryNotFoundException(source: String, inn: String) : SourceDataException(source, "ИНН $inn не найден")
