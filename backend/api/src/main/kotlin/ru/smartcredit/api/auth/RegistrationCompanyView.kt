package ru.smartcredit.api.auth

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.RegistryExtract
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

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
        statusTitle = when (e.status) {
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
