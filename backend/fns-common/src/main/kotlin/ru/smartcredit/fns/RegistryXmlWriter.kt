package ru.smartcredit.fns

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.UUID
import javax.xml.stream.XMLOutputFactory
import javax.xml.stream.XMLStreamWriter

/** Запись открытых сведений ФНС в windows-1251. */
internal object RegistryXmlWriter {
    private const val ENCODING = "windows-1251"
    private const val PROGRAM = "SmartCredit integration-mocks"

    fun write(extract: RegistryExtract): ByteArray {
        val out = ByteArrayOutputStream()
        val w = XMLOutputFactory.newInstance().createXMLStreamWriter(out, ENCODING)
        w.writeStartDocument(ENCODING, "1.0")
        when (extract.kind) {
            EntityKind.UL -> writeUl(w, extract)
            EntityKind.IP -> writeIp(w, extract)
        }
        w.writeEndDocument()
        w.close()
        return out.toByteArray()
    }

    private fun writeUl(w: XMLStreamWriter, e: RegistryExtract) {
        val grn = e.ogrn
        val date = e.registeredAt.toString()
        val record: XMLStreamWriter.() -> Unit = { empty("ГРНДата", "ГРН" to grn, "ДатаЗаписи" to date) }

        w.start("Файл",
            "ИдФайл" to "EGRUL_${e.inn}_${e.extractDate}", "ВерсФорм" to RegistryXml.EGRUL_FORMAT_VERSION,
            "ТипИнф" to "ЕГРЮЛ_ОТКР_СВЕД", "ВерсПрог" to PROGRAM, "КолДок" to "1")
        w.start("Документ", "ИдДок" to UUID.nameUUIDFromBytes(e.inn.toByteArray()).toString())
        w.start("СвЮЛ",
            "ДатаВып" to e.extractDate.toString(), "ОГРН" to e.ogrn, "ДатаОГРН" to date,
            "ИНН" to e.inn, "КПП" to requireNotNull(e.kpp) { "КПП обязателен для юрлица" },
            "СпрОПФ" to "ОКОПФ", "КодОПФ" to "12300", "ПолнНаимОПФ" to "Общество с ограниченной ответственностью")

        writeCompanyNames(w, e, record)
        writeCompanyAddress(w, e, record)
        writeCompanyRegistration(w, e, record)
        writeCapital(w, e, record)
        writeHead(w, e, record)
        writeFounders(w, e, record)

        writeActivities(w, e) { w.record() }

        w.start("СвЗапЕГРЮЛ", "ИдЗап" to "1", "ГРН" to grn, "ДатаЗап" to date)
        w.empty("ВидЗап", "КодСПВЗ" to "11001", "НаимВидЗап" to "Создание юридического лица")
        w.empty("СвРегОрг", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.writeEndElement()

        repeat(3) { w.writeEndElement() } // СвЮЛ, Документ, Файл
    }

    private fun writeIp(w: XMLStreamWriter, e: RegistryExtract) {
        val grn = e.ogrn
        val date = e.registeredAt.toString()
        val head = requireNotNull(e.head) { "ФИО обязательно для ИП" }
        val record: XMLStreamWriter.() -> Unit = { empty("ГРНИПДата", "ГРНИП" to grn, "ДатаЗаписи" to date) }

        w.start("Файл",
            "ИдФайл" to "EGRIP_${e.inn}_${e.extractDate}", "ВерсФорм" to RegistryXml.EGRIP_FORMAT_VERSION,
            "ТипИнф" to "ЕГРИП_ОТКР_СВЕД", "ВерсПрог" to PROGRAM, "КолДок" to "1")
        w.start("Документ", "ИдДок" to UUID.nameUUIDFromBytes(e.inn.toByteArray()).toString())
        w.start("СвИП",
            "ДатаВып" to e.extractDate.toString(), "ОГРНИП" to e.ogrn, "ДатаОГРНИП" to date,
            "ИННФЛ" to e.inn, "КодВидИП" to "1", "НаимВидИП" to "Индивидуальный предприниматель")

        w.start("СвФЛ", "Пол" to (e.gender ?: 1).toString())
        w.empty("ФИОРус", *fio(head))
        w.record()
        w.writeEndElement()

        w.start("СвГражд", "ВидГражд" to "1")
        w.record()
        w.writeEndElement()

        w.empty("СвРегИП", "ОГРНИП" to e.ogrn, "ДатаОГРНИП" to date)

        w.start("СвРегОрг", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.record()
        w.writeEndElement()

        w.start("СвУчетНО", "ИННФЛ" to e.inn, "ДатаПостУч" to date)
        w.empty("СвНО", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.record()
        w.writeEndElement()

        writeActivities(w, e) { w.record() }

        w.start("СвЗапЕГРИП", "ИдЗап" to "1", "ГРНИП" to grn, "ДатаЗап" to date)
        w.empty("ВидЗап", "КодСПВЗ" to "21001",
            "НаимВидЗап" to "Государственная регистрация физического лица в качестве индивидуального предпринимателя")
        w.empty("СвРегОрг", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.writeEndElement()

        repeat(3) { w.writeEndElement() } // СвИП, Документ, Файл
    }

    private fun writeActivities(w: XMLStreamWriter, e: RegistryExtract, record: () -> Unit) {
        if (e.mainActivity == null && e.extraActivities.isEmpty()) return
        w.start("СвОКВЭД")
        e.mainActivity?.let {
            w.start("СвОКВЭДОсн", "КодОКВЭД" to it.code, "НаимОКВЭД" to it.name, "ПрВерсОКВЭД" to "2014")
            record()
            w.writeEndElement()
        }
        e.extraActivities.forEach {
            w.start("СвОКВЭДДоп", "КодОКВЭД" to it.code, "НаимОКВЭД" to it.name, "ПрВерсОКВЭД" to "2014")
            record()
            w.writeEndElement()
        }
        w.writeEndElement()
    }

    private fun taxCode(e: RegistryExtract) = e.taxAuthorityCode ?: e.inn.take(4)
    private fun taxName(e: RegistryExtract) = e.taxAuthorityName ?: "Демонстрационная инспекция ФНС"

    private fun fio(p: PersonName): Array<Pair<String, String?>> =
        arrayOf("Фамилия" to p.lastName, "Имя" to p.firstName, "Отчество" to p.middleName)

    private fun parsePerson(name: String): PersonName {
        val parts = name.trim().split(Regex("\\s+"))
        return PersonName(parts.getOrElse(0) { name }, parts.getOrElse(1) { "" }, parts.getOrNull(2))
    }

    private fun XMLStreamWriter.start(name: String, vararg attrs: Pair<String, String?>) {
        writeStartElement(name)
        attrs.forEach { (k, v) -> if (v != null) writeAttribute(k, v) }
    }

    private fun XMLStreamWriter.empty(name: String, vararg attrs: Pair<String, String?>) {
        writeEmptyElement(name)
        attrs.forEach { (k, v) -> if (v != null) writeAttribute(k, v) }
    }

    private fun XMLStreamWriter.text(name: String, value: String) {
        writeStartElement(name)
        writeCharacters(value)
        writeEndElement()
    }


    private fun writeCompanyNames(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        w.start("СвНаимЮЛ", "НаимЮЛПолн" to e.fullName)
        w.record()
        e.shortName?.let { w.start("СвНаимЮЛСокр", "НаимСокр" to it); w.record(); w.writeEndElement() }
        w.writeEndElement()
    }

    private fun writeCompanyAddress(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        w.start("СвАдресЮЛ")
        w.start("СвМНЮЛ")
        w.text("Регион", e.regionCode ?: "01")
        w.text("НаимРегион", e.regionName ?: "Республика Адыгея")
        e.locality?.let { w.empty("НаселенПункт", "Вид" to "г.", "Наим" to it) }
        w.record()
        w.writeEndElement()
        w.writeEndElement()
    }

    private fun writeCompanyRegistration(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        val date = e.registeredAt.toString()
        w.start("СвОбрЮЛ", "ОГРН" to e.ogrn, "ДатаОГРН" to date)
        w.empty("СпОбрЮЛ", "КодСпОбрЮЛ" to "01", "НаимСпОбрЮЛ" to "Создание юридического лица")
        w.record()
        w.writeEndElement()

        w.start("СвРегОрг", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.record()
        w.writeEndElement()

        w.start("СвУчетНО", "ИНН" to e.inn, "КПП" to e.kpp, "ДатаПостУч" to date)
        w.empty("СвНО", "КодНО" to taxCode(e), "НаимНО" to taxName(e))
        w.record()
        w.writeEndElement()
    }

    private fun writeCapital(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        e.authorizedCapital?.let {
            w.start("СвУстКап", "НаимВидКап" to "УСТАВНЫЙ КАПИТАЛ", "СумКап" to it.toPlainString())
            w.record()
            w.writeEndElement()
        }
    }

    private fun writeHead(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        e.head?.let { head ->
            w.start("СведДолжнФЛ")
            w.start("СвФЛ", *fio(head))
            w.record()
            w.writeEndElement()
            w.start("СвДолжн", "ВидДолжн" to "02", "НаимВидДолжн" to "Руководитель юридического лица",
                "НаимДолжн" to (e.headTitle ?: "ГЕНЕРАЛЬНЫЙ ДИРЕКТОР"))
            w.record()
            w.writeEndElement()
            w.writeEndElement()
        }
    }

    private fun writeFounders(w: XMLStreamWriter, e: RegistryExtract, record: XMLStreamWriter.() -> Unit) {
        val grn = e.ogrn
        val date = e.registeredAt.toString()
        if (e.founders.isNotEmpty()) {
            w.start("СвУчредит")
            e.founders.forEach { f ->
                w.start("УчрФЛ")
                w.empty("ГРНДатаПерв", "ГРН" to grn, "ДатаЗаписи" to date)
                w.start("СвФЛ", *fio(parsePerson(f.name)))
                w.record()
                w.writeEndElement()
                w.start("ДоляУстКап", "НоминСтоим" to (f.nominalValue ?: BigDecimal.ZERO).toPlainString())
                f.sharePercent?.let { w.start("РазмерДоли"); w.text("Процент", it.toPlainString()); w.writeEndElement() }
                w.record()
                w.writeEndElement()
                w.writeEndElement()
            }
            w.writeEndElement()
        }
    }
}
