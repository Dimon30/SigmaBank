package ru.smartcredit.api.registry

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.RegistryNotFoundException
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.TaxpayerId
import java.time.Duration

@Service
class CompanyRegistry(private val source: RegistryClient) {
    private data class Entry(val extract: RegistryExtract, val createdAt: Long)
    private val cache = LinkedHashMap<String, Entry>(32, .75f, true)

    /** Свежая выписка для регистрации с сохранением формата её ошибок. */
    fun extract(inn: String): RegistryExtract = try {
        fetch(inn)
    } catch (e: SourceDataException) {
        throw UnprocessableException("REGISTRY_ERROR", "Не удалось проверить сведения об ИНН в реестре")
    }

    /** Очная сверка и последующее сохранение используют одну и ту же недавнюю выписку. */
    fun recentExtract(inn: String, reuseCached: (RegistryExtract) -> Boolean = { true }): RegistryExtract {
        val cached = synchronized(cache) { cache[inn] }
        if (cached != null && System.nanoTime() - cached.createdAt < TTL_NANOS && reuseCached(cached.extract)) {
            return cached.extract
        }
        val extract = try {
            fetch(inn)
        } catch (e: UnprocessableException) {
            synchronized(cache) { cache.remove(inn, cached) }
            throw e
        } catch (e: SourceDataException) {
            throw unavailable()
        }
        synchronized(cache) {
            cache[inn] = Entry(extract, System.nanoTime())
            if (cache.size > MAX_ENTRIES) cache.remove(cache.keys.first())
        }
        return extract
    }

    private fun fetch(inn: String): RegistryExtract = try {
        source.extract(inn).also {
            if (it.inn != inn || it.kind != TaxpayerId.kindOf(inn))
                throw SourceDataException(RegistryClient.SOURCE, "Выписка не соответствует запрошенному ИНН")
        }
    } catch (e: RegistryNotFoundException) {
        throw UnprocessableException("REGISTRY_NOT_FOUND", "ИНН не найден в ЕГРЮЛ/ЕГРИП. Проверьте номер")
    } catch (e: SourceUnavailableException) {
        throw unavailable()
    }

    private fun unavailable() = ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRY_UNAVAILABLE",
        "Не удалось получить сведения из ЕГРЮЛ/ЕГРИП. Попробуйте ещё раз")

    companion object {
        private const val MAX_ENTRIES = 256
        private val TTL_NANOS = Duration.ofMinutes(2).toNanos()

        fun checkedInn(raw: String): String = raw.trim().also { inn ->
            if (!inn.all { it in '0'..'9' } || !TaxpayerId.isValid(inn))
                throw BadRequestException("BAD_INN", "Проверьте ИНН организации или ИП")
        }
    }
}
