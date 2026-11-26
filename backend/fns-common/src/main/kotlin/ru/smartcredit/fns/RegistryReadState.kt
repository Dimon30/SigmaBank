package ru.smartcredit.fns

import java.math.BigDecimal
import java.time.LocalDate

internal class RegistryReadState {
    var kind: EntityKind? = null
    var inn: String? = null
    var ogrn: String? = null
    var kpp: String? = null
    var fullName: String? = null
    var shortName: String? = null
    var registeredAt: LocalDate? = null
    var extractDate: LocalDate? = null
    var status = EntityStatus.ACTIVE
    var statusText: String? = null
    var regionCode: String? = null
    var regionName: String? = null
    var locality: String? = null
    var head: PersonName? = null
    var headTitle: String? = null
    var gender: Int? = null
    val founders = mutableListOf<Founder>()
    var founderName: String? = null
    var founderInn: String? = null
    var founderNominal: BigDecimal? = null
    var founderShare: BigDecimal? = null
    var capital: BigDecimal? = null
    var main: Activity? = null
    val extra = mutableListOf<Activity>()
    var taxCode: String? = null
    var taxName: String? = null

    fun build(): RegistryExtract {
        val kind = requireNotNull(kind) { "Не найден ни СвЮЛ, ни СвИП — это не выписка ЕГРЮЛ/ЕГРИП" }
        val headName = head
        return RegistryExtract(
            kind = kind,
            inn = requireNotNull(inn) { "В выписке нет ИНН" },
            ogrn = requireNotNull(ogrn) { "В выписке нет ОГРН/ОГРНИП" },
            kpp = kpp,
            fullName = fullName ?: "Индивидуальный предприниматель ${headName?.full.orEmpty()}".trim(),
            shortName = shortName ?: headName?.let { ipShortName(it) },
            registeredAt = requireNotNull(registeredAt) { "В выписке нет даты регистрации" },
            status = status,
            statusText = statusText,
            regionCode = regionCode,
            regionName = regionName,
            locality = locality,
            head = headName,
            headTitle = headTitle ?: if (kind == EntityKind.IP) "Индивидуальный предприниматель" else null,
            gender = gender,
            founders = founders.toList(),
            authorizedCapital = capital,
            mainActivity = main,
            extraActivities = extra.toList(),
            taxAuthorityCode = taxCode,
            taxAuthorityName = taxName,
            extractDate = extractDate ?: LocalDate.now(),
        )
    }

    private fun ipShortName(p: PersonName) =
        "ИП ${p.lastName} ${p.firstName.take(1)}.${p.middleName?.take(1)?.let { " $it." }.orEmpty()}"
}

