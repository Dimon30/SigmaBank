package ru.smartcredit.fns

import org.xml.sax.ErrorHandler
import org.xml.sax.SAXParseException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLOutputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader
import javax.xml.stream.XMLStreamWriter
import javax.xml.transform.stream.StreamSource
import javax.xml.validation.Schema
import javax.xml.validation.SchemaFactory

/**
 * Выписки ЕГРЮЛ (формат 4.07) и ЕГРИП (формат 4.06) в XML по схемам ФНС
 * из приказа ФНС России от 06.06.2023 № ЕД-7-14/382@ (resources: fns/xsd).
 *
 * Записываются открытые сведения (ТипИнф = *_ОТКР_СВЕД) в кодировке windows-1251, как в файлах ФНС.
 * Чтение устойчиво к лишним элементам: берётся только то, что нужно кредитному процессу.
 */
object RegistryXml {
    const val EGRUL_FORMAT_VERSION = "4.07"
    const val EGRIP_FORMAT_VERSION = "4.06"
    private const val ENCODING = "windows-1251"
    private const val PROGRAM = "SmartCredit integration-mocks"
    private const val EGRUL_XSD = "/fns/xsd/VO_RUGF_2_311_26_04_07_01.xsd"
    private const val EGRIP_XSD = "/fns/xsd/VO_RIGF_2_311_27_04_06_01.xsd"

    // ---------------------------------------------------------------- запись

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
            "ИдФайл" to "EGRUL_${e.inn}_${e.extractDate}", "ВерсФорм" to EGRUL_FORMAT_VERSION,
            "ТипИнф" to "ЕГРЮЛ_ОТКР_СВЕД", "ВерсПрог" to PROGRAM, "КолДок" to "1")
        w.start("Документ", "ИдДок" to UUID.nameUUIDFromBytes(e.inn.toByteArray()).toString())
        w.start("СвЮЛ",
            "ДатаВып" to e.extractDate.toString(), "ОГРН" to e.ogrn, "ДатаОГРН" to date,
            "ИНН" to e.inn, "КПП" to requireNotNull(e.kpp) { "КПП обязателен для юрлица" },
            "СпрОПФ" to "ОКОПФ", "КодОПФ" to "12300", "ПолнНаимОПФ" to "Общество с ограниченной ответственностью")

        w.start("СвНаимЮЛ", "НаимЮЛПолн" to e.fullName)
        w.record()
        e.shortName?.let { w.start("СвНаимЮЛСокр", "НаимСокр" to it); w.record(); w.writeEndElement() }
        w.writeEndElement()

        w.start("СвАдресЮЛ")
        w.start("СвМНЮЛ")
        w.text("Регион", e.regionCode ?: "01")
        w.text("НаимРегион", e.regionName ?: "Республика Адыгея")
        e.locality?.let { w.empty("НаселенПункт", "Вид" to "г.", "Наим" to it) }
        w.record()
        w.writeEndElement()
        w.writeEndElement()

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

        e.authorizedCapital?.let {
            w.start("СвУстКап", "НаимВидКап" to "УСТАВНЫЙ КАПИТАЛ", "СумКап" to it.toPlainString())
            w.record()
            w.writeEndElement()
        }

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
            "ИдФайл" to "EGRIP_${e.inn}_${e.extractDate}", "ВерсФорм" to EGRIP_FORMAT_VERSION,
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

    // ---------------------------------------------------------------- чтение

    fun read(xml: ByteArray): RegistryExtract {
        val factory = XMLInputFactory.newInstance().apply {
            // Защита от XXE: внешние сущности и DTD запрещены
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        }
        val r = factory.createXMLStreamReader(ByteArrayInputStream(xml))
        val path = ArrayDeque<String>()
        val s = ReadState()
        try {
            while (r.hasNext()) {
                when (r.next()) {
                    XMLStreamConstants.START_ELEMENT -> {
                        path.addLast(r.localName)
                        onStart(path, r, s)
                    }
                    XMLStreamConstants.END_ELEMENT -> {
                        onEnd(path, s)
                        path.removeLast()
                    }
                }
            }
        } finally {
            r.close()
        }
        return s.build()
    }

    private class ReadState {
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

    private fun onStart(path: ArrayDeque<String>, r: XMLStreamReader, s: ReadState) {
        val name = path.last()
        val parent = path.getOrNull(path.size - 2)
        fun attr(n: String): String? = r.getAttributeValue(null, n)
        fun date(n: String): LocalDate? = attr(n)?.let(LocalDate::parse)
        fun person() = PersonName(attr("Фамилия").orEmpty(), attr("Имя").orEmpty(), attr("Отчество"))

        when {
            name == "СвЮЛ" -> {
                s.kind = EntityKind.UL
                s.ogrn = attr("ОГРН"); s.inn = attr("ИНН"); s.kpp = attr("КПП")
                s.registeredAt = date("ДатаОГРН"); s.extractDate = date("ДатаВып")
            }
            name == "СвИП" -> {
                s.kind = EntityKind.IP
                s.ogrn = attr("ОГРНИП"); s.inn = attr("ИННФЛ")
                s.registeredAt = date("ДатаОГРНИП"); s.extractDate = date("ДатаВып")
            }
            name == "СвНаимЮЛ" && parent == "СвЮЛ" -> s.fullName = attr("НаимЮЛПолн")
            name == "СвНаимЮЛСокр" -> s.shortName = attr("НаимСокр")
            name == "Регион" && parent == "СвМНЮЛ" -> s.regionCode = r.elementText.also { path.removeLast() }
            name == "НаимРегион" && parent == "СвМНЮЛ" -> s.regionName = r.elementText.also { path.removeLast() }
            name == "НаселенПункт" && parent == "СвМНЮЛ" -> s.locality = s.locality ?: attr("Наим")
            name == "ГородСелПоселен" && parent == "СвМНЮЛ" -> s.locality = attr("Наим")
            name == "АдресРФ" -> s.regionCode = s.regionCode ?: attr("КодРегион")
            name == "Регион" && parent == "АдресРФ" ->
                s.regionName = s.regionName ?: listOfNotNull(attr("НаимРегион"), attr("ТипРегион")).joinToString(" ")
            name == "Город" && parent == "АдресРФ" -> s.locality = s.locality ?: attr("НаимГород")
            name == "СвНО" && parent == "СвУчетНО" -> { s.taxCode = attr("КодНО"); s.taxName = attr("НаимНО") }
            name == "СвСтатус" && parent == "СвСтатус" -> {
                s.statusText = attr("НаимСтатусЮЛ")
                if (s.status == EntityStatus.ACTIVE) s.status = EntityStatus.LIQUIDATING
            }
            name == "СвПрекрЮЛ" || name == "СвПрекращ" -> s.status = EntityStatus.TERMINATED
            name == "СпПрекрЮЛ" -> s.statusText = attr("НаимСпПрекрЮЛ")
            name == "СвУстКап" -> s.capital = attr("СумКап")?.toBigDecimalOrNull()
            name == "СвФЛ" && parent == "СведДолжнФЛ" -> if (s.head == null) s.head = person()
            name == "СвДолжн" && parent == "СведДолжнФЛ" -> if (s.headTitle == null) s.headTitle = attr("НаимДолжн")
            name == "СвФЛ" && parent == "СвИП" -> s.gender = attr("Пол")?.toIntOrNull()
            name == "ФИОРус" && parent == "СвФЛ" -> s.head = person()
            name == "СвФЛ" && parent == "УчрФЛ" -> s.founderName = person().full
            name == "НаимИННЮЛ" && parent == "УчрЮЛРос" -> { s.founderName = attr("НаимЮЛПолн"); s.founderInn = attr("ИНН") }
            name == "ДоляУстКап" -> s.founderNominal = attr("НоминСтоим")?.toBigDecimalOrNull()
            name == "Процент" && parent == "РазмерДоли" ->
                s.founderShare = r.elementText.toBigDecimalOrNull().also { path.removeLast() }
            name == "СвОКВЭДОсн" -> s.main = Activity(attr("КодОКВЭД").orEmpty(), attr("НаимОКВЭД").orEmpty())
            name == "СвОКВЭДДоп" -> s.extra += Activity(attr("КодОКВЭД").orEmpty(), attr("НаимОКВЭД").orEmpty())
        }
    }

    private fun onEnd(path: ArrayDeque<String>, s: ReadState) {
        if (path.last() == "УчрФЛ" || path.last() == "УчрЮЛРос") {
            s.founderName?.let { s.founders += Founder(it, s.founderInn, s.founderShare, s.founderNominal) }
            s.founderName = null; s.founderInn = null; s.founderShare = null; s.founderNominal = null
        }
    }

    // ---------------------------------------------------------------- валидация

    private val egrulSchema: Schema by lazy { loadSchema(EGRUL_XSD) }
    private val egripSchema: Schema by lazy { loadSchema(EGRIP_XSD) }

    /** Проверка XML по официальной XSD ФНС. Возвращает список ошибок (пустой — документ валиден). */
    fun validate(xml: ByteArray, kind: EntityKind): List<String> {
        val errors = mutableListOf<String>()
        val validator = (if (kind == EntityKind.UL) egrulSchema else egripSchema).newValidator()
        validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        validator.errorHandler = object : ErrorHandler {
            override fun warning(e: SAXParseException) = Unit
            override fun error(e: SAXParseException) { errors += "строка ${e.lineNumber}: ${e.message}" }
            override fun fatalError(e: SAXParseException) { errors += "строка ${e.lineNumber}: ${e.message}" }
        }
        validator.validate(StreamSource(ByteArrayInputStream(xml)))
        return errors
    }

    private fun loadSchema(resource: String): Schema {
        val factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        val stream = requireNotNull(RegistryXml::class.java.getResourceAsStream(resource)) { "Нет схемы $resource" }
        return stream.use { factory.newSchema(StreamSource(it)) }
    }
}
