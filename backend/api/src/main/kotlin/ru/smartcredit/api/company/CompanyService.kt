package ru.smartcredit.api.company

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.Founder
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

data class ActivityView(val code: String, val name: String, val section: String?, val sectionName: String?)

data class RegistrySource(
    val register: String,
    val format: String,
    val syncedAt: OffsetDateTime?,
    val simulated: Boolean = true,
    val available: Boolean = true,
    val message: String? = null,
)

data class CompanyView(
    val id: UUID,
    val inn: String,
    val kind: EntityKind,
    val kindTitle: String,
    val displayName: String,
    val brand: String?,
    val fullName: String?,
    val shortName: String?,
    val ogrn: String?,
    val kpp: String?,
    val registeredAt: LocalDate?,
    val businessAgeMonths: Int?,
    val status: EntityStatus?,
    val statusTitle: String,
    val region: String?,
    val locality: String?,
    val headName: String?,
    val headTitle: String?,
    val founders: List<Founder>,
    val authorizedCapital: BigDecimal?,
    val mainActivity: ActivityView?,
    val extraActivities: List<ActivityView>,
    val taxAuthority: String?,
    val source: RegistrySource,
    val contactPhone: String?,
    val contactEmail: String?,
    val website: String?,
    val actualAddress: String?,
    val description: String?,
)

@Service
class CompanyService(
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun get(id: UUID): Company = companies.findById(id) ?: throw NotFoundException("Компания не найдена")

    fun updateProfile(id: UUID, request: CompanyProfileUpdate): CompanyView {
        val value = request.validated()
        if (companies.updateProfile(id, value) != 1) throw NotFoundException("Компания не найдена")
        return CompanyViews.toView(get(id))
    }

    /** Сведения о компании; при первом обращении подтягиваются из ЕГРЮЛ/ЕГРИП. */
    fun view(id: UUID): CompanyView {
        val company = get(id)
        if (company.registrySyncedAt != null) return CompanyViews.toView(company, null)
        return refresh(id)
    }

    /** Повторный запрос выписки. Если реестр недоступен — отдаём то, что есть, с пометкой. */
    fun refresh(id: UUID): CompanyView {
        val company = get(id)
        val problem = try {
            companies.applyRegistry(id, registry.extract(company.inn))
            null
        } catch (e: SourceUnavailableException) {
            log.warn("Реестр недоступен при обновлении компании {}: {}", id, e.message)
            "Реестр временно недоступен — показаны последние полученные сведения"
        } catch (e: SourceDataException) {
            log.warn("Реестр вернул некорректные данные для компании {}: {}", id, e.message)
            "Реестр вернул данные не по формату ФНС — сведения не обновлены"
        }
        return CompanyViews.toView(get(id), problem)
    }

}
