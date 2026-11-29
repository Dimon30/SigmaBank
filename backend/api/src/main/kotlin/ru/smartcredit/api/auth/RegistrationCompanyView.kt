package ru.smartcredit.api.auth

import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.RegistryExtract

internal object RegistrationCompanyView {
    fun view(e: RegistryExtract, registered: Boolean) = RegistrationCompany(
        inn = e.inn,
        kind = e.kind,
        kindTitle = if (e.kind == EntityKind.UL) "Юридическое лицо" else "Индивидуальный предприниматель",
        name = e.shortName ?: e.fullName,
        ogrn = e.ogrn,
        kpp = e.kpp,
        registeredAt = e.registeredAt,
        active = e.status == EntityStatus.ACTIVE,
        statusTitle = e.statusText ?: when (e.status) {
            EntityStatus.ACTIVE -> "Действующая"
            EntityStatus.LIQUIDATING -> "В процессе ликвидации"
            EntityStatus.TERMINATED -> "Прекратила деятельность"
        },
        address = listOfNotNull(e.regionName, e.locality?.let { "г. $it" }).joinToString(", ").ifEmpty { null },
        headName = e.head?.full,
        headTitle = e.headTitle,
        mainActivity = e.mainActivity?.let { "${it.code} — ${it.name}" },
        alreadyRegistered = registered,
        positions = if (e.kind == EntityKind.IP) IP_POSITIONS else UL_POSITIONS,
    )

        private val UL_POSITIONS = listOf("Генеральный директор", "Главный бухгалтер", "Финансовый директор", "Сотрудник по доверенности")
        private val IP_POSITIONS = listOf("Индивидуальный предприниматель", "Бухгалтер", "Сотрудник по доверенности")

}
