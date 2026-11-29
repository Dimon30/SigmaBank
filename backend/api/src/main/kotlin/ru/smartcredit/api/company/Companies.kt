package ru.smartcredit.api.company

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.Founder
import ru.smartcredit.fns.RegistryExtract
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

data class Company(
    val id: UUID,
    val inn: String,
    val kind: EntityKind,
    val brand: String?,
    val ogrn: String?,
    val kpp: String?,
    val fullName: String?,
    val shortName: String?,
    val registeredAt: LocalDate?,
    val status: EntityStatus?,
    val statusText: String?,
    val regionCode: String?,
    val regionName: String?,
    val locality: String?,
    val headName: String?,
    val headTitle: String?,
    val founders: List<Founder>,
    val authorizedCapital: BigDecimal?,
    val okvedMain: String?,
    val okvedMainName: String?,
    val okvedExtra: List<Activity>,
    val taxAuthority: String?,
    val registrySyncedAt: OffsetDateTime?,
    val contactPhone: String? = null,
    val contactEmail: String? = null,
    val website: String? = null,
    val actualAddress: String? = null,
    val description: String? = null,
) {
    val displayName: String get() = brand ?: shortName ?: fullName ?: "ИНН $inn"
}

@Repository
class CompanyRepository(private val jdbc: JdbcClient, private val json: Jsonb) {
    private val mapper = RowMapper { rs, _ ->
        Company(
            id = rs.getObject("id", UUID::class.java),
            inn = rs.getString("inn"),
            kind = EntityKind.valueOf(rs.getString("kind")),
            brand = rs.getString("brand"),
            ogrn = rs.getString("ogrn"),
            kpp = rs.getString("kpp"),
            fullName = rs.getString("full_name"),
            shortName = rs.getString("short_name"),
            registeredAt = rs.getObject("registered_at", LocalDate::class.java),
            status = rs.getString("status")?.let(EntityStatus::valueOf),
            statusText = rs.getString("status_text"),
            regionCode = rs.getString("region_code"),
            regionName = rs.getString("region_name"),
            locality = rs.getString("locality"),
            headName = rs.getString("head_name"),
            headTitle = rs.getString("head_title"),
            founders = json.readList(rs.getString("founders"), Founder::class.java),
            authorizedCapital = rs.getBigDecimal("authorized_capital"),
            okvedMain = rs.getString("okved_main"),
            okvedMainName = rs.getString("okved_main_name"),
            okvedExtra = json.readList(rs.getString("okved_extra"), Activity::class.java),
            taxAuthority = rs.getString("tax_authority"),
            registrySyncedAt = rs.getObject("registry_synced_at", OffsetDateTime::class.java),
            contactPhone = rs.getString("contact_phone"),
            contactEmail = rs.getString("contact_email"),
            website = rs.getString("website"),
            actualAddress = rs.getString("actual_address"),
            description = rs.getString("description"),
        )
    }

    fun findById(id: UUID): Company? =
        jdbc.sql("select * from companies where id = :id").param("id", id).query(mapper).optional().orElse(null)

    fun findByInn(inn: String): Company? =
        jdbc.sql("select * from companies where inn = :inn").param("inn", inn).query(mapper).optional().orElse(null)

    fun updateProfile(id: UUID, value: CompanyProfileUpdate) = jdbc.sql(
        """update companies set brand = :brand, contact_phone = :phone, contact_email = :email,
            website = :website, actual_address = :address, description = :description, updated_at = now()
            where id = :id""",
    ).param("id", id).param("brand", value.brand.ifEmpty { null }).param("phone", value.contactPhone.ifEmpty { null })
        .param("email", value.contactEmail.ifEmpty { null }).param("website", value.website.ifEmpty { null })
        .param("address", value.actualAddress.ifEmpty { null }).param("description", value.description.ifEmpty { null }).update()

    /** Создаёт компанию с минимальными сведениями; остальное подтянется из реестра. */
    fun insertIfAbsent(id: UUID, inn: String, kind: EntityKind, brand: String?): UUID {
        jdbc.sql(
            "insert into companies (id, inn, kind, brand) values (:id, :inn, :kind, :brand) on conflict (inn) do nothing",
        ).param("id", id).param("inn", inn).param("kind", kind.name).param("brand", brand).update()
        return findByInn(inn)!!.id
    }

    fun applyRegistry(id: UUID, e: RegistryExtract) {
        jdbc.sql(
            """
            update companies set
                ogrn = :ogrn, kpp = :kpp, full_name = :full, short_name = :short, registered_at = :registered,
                status = :status, status_text = :statusText, region_code = :regionCode, region_name = :regionName,
                locality = :locality, head_name = :head, head_title = :headTitle,
                founders = cast(:founders as jsonb), authorized_capital = :capital,
                okved_main = :okved, okved_main_name = :okvedName, okved_extra = cast(:okvedExtra as jsonb),
                tax_authority = :tax, registry_synced_at = now(), updated_at = now()
            where id = :id
            """,
        )
            .param("id", id).param("ogrn", e.ogrn).param("kpp", e.kpp).param("full", e.fullName)
            .param("short", e.shortName).param("registered", e.registeredAt).param("status", e.status.name)
            .param("statusText", e.statusText).param("regionCode", e.regionCode).param("regionName", e.regionName)
            .param("locality", e.locality).param("head", e.head?.full).param("headTitle", e.headTitle)
            .param("founders", json.write(e.founders)).param("capital", e.authorizedCapital)
            .param("okved", e.mainActivity?.code).param("okvedName", e.mainActivity?.name)
            .param("okvedExtra", json.write(e.extraActivities))
            .param("tax", listOfNotNull(e.taxAuthorityCode, e.taxAuthorityName).joinToString(" — ").ifBlank { null })
            .update()
    }
}
