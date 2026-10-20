package ru.smartcredit.api.company

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.slf4j.LoggerFactory
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.Founder
import ru.smartcredit.fns.Okved
import ru.smartcredit.fns.RegistryXml
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.Period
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
)

@Service
class CompanyService(
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun get(id: UUID): Company = companies.findById(id) ?: throw NotFoundException("Компания не найдена")

    /** Сведения о компании; при первом обращении подтягиваются из ЕГРЮЛ/ЕГРИП. */
    fun view(id: UUID): CompanyView {
        val company = get(id)
        if (company.registrySyncedAt != null) return toView(company, null)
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
        return toView(get(id), problem)
    }

    fun toView(c: Company, problem: String? = null) = CompanyView(
        id = c.id,
        inn = c.inn,
        kind = c.kind,
        kindTitle = if (c.kind == EntityKind.UL) "Юридическое лицо" else "Индивидуальный предприниматель",
        displayName = c.displayName,
        brand = c.brand,
        fullName = c.fullName,
        shortName = c.shortName,
        ogrn = c.ogrn,
        kpp = c.kpp,
        registeredAt = c.registeredAt,
        businessAgeMonths = c.registeredAt?.let { Period.between(it, LocalDate.now()).toTotalMonths().toInt() },
        status = c.status,
        statusTitle = when (c.status) {
            EntityStatus.ACTIVE -> "Действующая"
            EntityStatus.LIQUIDATING -> c.statusText ?: "В процессе ликвидации"
            EntityStatus.TERMINATED -> c.statusText ?: "Деятельность прекращена"
            null -> "Нет сведений"
        },
        region = c.regionName,
        locality = c.locality,
        headName = c.headName,
        headTitle = c.headTitle,
        founders = c.founders,
        authorizedCapital = c.authorizedCapital,
        mainActivity = c.okvedMain?.let { activity(Activity(it, c.okvedMainName.orEmpty())) },
        extraActivities = c.okvedExtra.map(::activity),
        taxAuthority = c.taxAuthority,
        source = RegistrySource(
            register = if (c.kind == EntityKind.UL) "ЕГРЮЛ" else "ЕГРИП",
            format = if (c.kind == EntityKind.UL) {
                "Формат сведений ЕГРЮЛ ${RegistryXml.EGRUL_FORMAT_VERSION} (ФНС России)"
            } else {
                "Формат сведений ЕГРИП ${RegistryXml.EGRIP_FORMAT_VERSION} (ФНС России)"
            },
            syncedAt = c.registrySyncedAt,
            available = problem == null,
            message = problem,
        ),
    )

    private fun activity(a: Activity): ActivityView {
        val section = Okved.sectionOf(a.code)
        return ActivityView(a.code, a.name, section?.toString(), section?.let { Okved.SECTIONS[it] })
    }
}

@RestController
@RequestMapping("/api/v1/client/company")
@Tag(name = "client-company", description = "Компания клиента: сведения из ЕГРЮЛ/ЕГРИП")
class ClientCompanyController(private val service: CompanyService) {

    @GetMapping
    @Operation(summary = "Сведения о компании (при первом обращении — из ЕГРЮЛ/ЕГРИП)")
    fun get(@AuthenticationPrincipal jwt: Jwt) = service.view(CurrentUser.from(jwt).requireCompany())

    @PostMapping("/refresh")
    @Operation(summary = "Обновить сведения из ЕГРЮЛ/ЕГРИП")
    fun refresh(@AuthenticationPrincipal jwt: Jwt) = service.refresh(CurrentUser.from(jwt).requireCompany())
}
