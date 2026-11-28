package ru.smartcredit.api.auth

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.RegistryNotFoundException
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.RegistryExtract

@Service
class RegistrationRegistry(private val registry: RegistryClient) {
    fun extract(inn: String): RegistryExtract = try {
        registry.extract(inn)
    } catch (e: RegistryNotFoundException) {
        throw UnprocessableException("REGISTRY_NOT_FOUND", "ИНН не найден в ЕГРЮЛ/ЕГРИП. Проверьте номер")
    } catch (e: SourceUnavailableException) {
        throw ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRY_UNAVAILABLE", "Реестр ЕГРЮЛ/ЕГРИП сейчас недоступен — попробуйте через минуту")
    } catch (e: SourceDataException) {
        throw UnprocessableException("REGISTRY_ERROR", "Не удалось проверить сведения об ИНН в реестре")
    }

}
