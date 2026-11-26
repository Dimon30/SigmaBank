package ru.smartcredit.mocks.sources

import org.springframework.stereotype.Component
import ru.smartcredit.mocks.common.SourceBadRequestException
import ru.smartcredit.mocks.registry.CompanyProfile
import ru.smartcredit.mocks.registry.CompanyRegistry

/** Общий профиль симулятора; проверяется до применения задержек и сбоев источника. */
@Component
class SourceProfiles(private val registry: CompanyRegistry) {
    fun load(inn: String): CompanyProfile =
        registry.find(inn) ?: throw SourceBadRequestException("INVALID_INN", "ИНН $inn не прошёл проверку контрольных чисел")
}
