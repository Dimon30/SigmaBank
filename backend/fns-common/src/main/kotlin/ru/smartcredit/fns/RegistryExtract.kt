package ru.smartcredit.fns

import java.math.BigDecimal
import java.time.LocalDate

enum class EntityStatus { ACTIVE, LIQUIDATING, TERMINATED }

data class PersonName(val lastName: String, val firstName: String, val middleName: String? = null) {
    val full: String get() = listOfNotNull(lastName, firstName, middleName).joinToString(" ")
}

data class Founder(
    val name: String,
    /** ИНН учредителя-юрлица; для учредителей-физлиц в открытых сведениях не раскрывается. */
    val inn: String? = null,
    val sharePercent: BigDecimal? = null,
    val nominalValue: BigDecimal? = null,
)

data class Activity(val code: String, val name: String)

/**
 * Сведения из ЕГРЮЛ/ЕГРИП в объёме, нужном кредитному процессу.
 * Соответствует открытым сведениям выписки (ТипИнф = ЕГРЮЛ_ОТКР_СВЕД / ЕГРИП_ОТКР_СВЕД).
 */
data class RegistryExtract(
    val kind: EntityKind,
    val inn: String,
    /** ОГРН для юрлица, ОГРНИП для ИП. */
    val ogrn: String,
    val kpp: String? = null,
    val fullName: String,
    val shortName: String? = null,
    val registeredAt: LocalDate,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val statusText: String? = null,
    val regionCode: String? = null,
    val regionName: String? = null,
    val locality: String? = null,
    /** Руководитель юрлица; для ИП — сам предприниматель. */
    val head: PersonName? = null,
    val headTitle: String? = null,
    /** Пол ИП по ЕГРИП: 1 — мужской, 2 — женский. */
    val gender: Int? = null,
    val founders: List<Founder> = emptyList(),
    val authorizedCapital: BigDecimal? = null,
    val mainActivity: Activity? = null,
    val extraActivities: List<Activity> = emptyList(),
    val taxAuthorityCode: String? = null,
    val taxAuthorityName: String? = null,
    val extractDate: LocalDate = LocalDate.now(),
)
