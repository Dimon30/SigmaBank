package ru.smartcredit.api.inperson

import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.registry.CompanyRegistry
import ru.smartcredit.api.salesagent.DirectReferralAttribution
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.PersonName

data class SalesCompanyCard(
    val inn: String,
    val name: String,
    val kind: EntityKind,
    val ogrn: String,
    val representativeName: String?,
    val active: Boolean,
)

internal fun PersonName?.forPassportComparison(): String? {
    if (this == null || !lastName.any(Char::isLetter) || !firstName.any(Char::isLetter)) return null
    return listOfNotNull(lastName.trim(), firstName.trim(), middleName?.trim()?.takeIf(String::isNotEmpty)).joinToString(" ")
}

@RestController
class SalesCompanyLookup internal constructor(
    private val registry: CompanyRegistry,
    private val access: DirectReferralAttribution,
) {
    @GetMapping("/api/v1/sales/company-lookup")
    @Operation(operationId = "lookupSalesCompany", summary = "Сведения ЕГРЮЛ/ЕГРИП для очной сверки")
    fun lookup(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam inn: String,
        @RequestParam(defaultValue = "false") refreshRepresentative: Boolean,
    ): ResponseEntity<SalesCompanyCard> {
        access.requireAgent(CurrentUser.from(jwt))
        val e = registry.recentExtract(CompanyRegistry.checkedInn(inn)) { cached ->
            !refreshRepresentative || cached.status != EntityStatus.ACTIVE || cached.head.forPassportComparison() != null
        }
        val card = SalesCompanyCard(e.inn, e.shortName ?: e.fullName, e.kind, e.ogrn, e.head.forPassportComparison(), e.status == EntityStatus.ACTIVE)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(card)
    }
}
