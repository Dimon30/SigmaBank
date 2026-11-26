package ru.smartcredit.mocks.egrul

import ru.smartcredit.fns.RegistryXmlWriter
import java.time.LocalDate

import ru.smartcredit.mocks.registry.CompanyProfile
internal object RegistryExtractXml {
    fun write(profile: CompanyProfile): ByteArray = RegistryXmlWriter.write(profile.extract.copy(extractDate = LocalDate.now()))
}
