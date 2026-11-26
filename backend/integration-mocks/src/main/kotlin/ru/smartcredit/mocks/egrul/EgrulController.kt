package ru.smartcredit.mocks.egrul

import ru.smartcredit.fns.RegistryXmlWriter
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.fns.RegistryXml
import ru.smartcredit.mocks.common.Simulation
import ru.smartcredit.mocks.common.Source
import ru.smartcredit.mocks.common.SourceBadRequestException
import ru.smartcredit.mocks.registry.CompanyRegistry
import java.time.LocalDate

@RestController
@RequestMapping("/egrul/v1")
@Tag(name = "egrul", description = "ЕГРЮЛ/ЕГРИП: выписка по ИНН в XML по формату ФНС (ЕГРЮЛ 4.07, ЕГРИП 4.06)")
class EgrulController(private val registry: CompanyRegistry, private val simulation: Simulation) {

    @GetMapping("/extract", produces = ["application/xml"])
    @Operation(
        summary = "Выписка из ЕГРЮЛ (ИНН из 10 цифр) или ЕГРИП (12 цифр)",
        description = "Открытые сведения (ТипИнф = ЕГРЮЛ_ОТКР_СВЕД / ЕГРИП_ОТКР_СВЕД), кодировка windows-1251, " +
            "структура по XSD приказа ФНС России от 06.06.2023 № ЕД-7-14/382@.",
    )
    fun extract(@Parameter(description = "ИНН юрлица или ИП") @RequestParam inn: String): ResponseEntity<ByteArray> {
        val profile = registry.find(inn)
            ?: throw SourceBadRequestException("INVALID_INN", "ИНН $inn не прошёл проверку контрольных чисел")
        simulation.before(Source.EGRUL, inn)
        val xml = RegistryXmlWriter.write(profile.extract.copy(extractDate = LocalDate.now()))
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/xml;charset=windows-1251"))
            .body(xml)
    }
}
