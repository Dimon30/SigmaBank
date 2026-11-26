package ru.smartcredit.api.company

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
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

object CompanyViews {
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
