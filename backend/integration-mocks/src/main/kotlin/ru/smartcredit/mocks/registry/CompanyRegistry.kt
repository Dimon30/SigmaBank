package ru.smartcredit.mocks.registry

import org.springframework.stereotype.Component
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.TaxpayerId

/** Демо-профили и детерминированные сведения для остальных корректных ИНН. */
@Component
class CompanyRegistry {
    fun find(inn: String): CompanyProfile? {
        if (!TaxpayerId.isValid(inn)) return null
        return DemoPersonas.find(inn) ?: GeneratedCompanyProfile.create(inn)
    }
}
internal object GeneratedCompanyProfile {
    fun create(inn: String): CompanyProfile {
        val seed = CompanyGenerationSeed.create(inn)
        val extract = GeneratedRegistryExtract.create(seed)
        val finance = GeneratedCompanyFinance.create(seed)
        return GeneratedProfileAssembler.create(extract, finance)
    }
}

/** Проекция сгенерированных разделов в общий контракт профиля источников. */
internal object GeneratedProfileAssembler {
    fun create(extract: RegistryExtract, finance: GeneratedFinance): CompanyProfile =
        CompanyProfile(extract, null, finance.taxpayer, finance.financials, finance.creditHistory, finance.monthlyTurnover)
}
