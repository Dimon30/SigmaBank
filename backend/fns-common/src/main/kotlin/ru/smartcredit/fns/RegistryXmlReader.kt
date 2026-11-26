package ru.smartcredit.fns

import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

internal typealias RegistryElementHandler = (RegistryElement, RegistryReadState) -> Unit

/** Контекст текущего элемента; чтение текста потребляет закрывающий XML-тег. */
internal class RegistryElement(private val path: ArrayDeque<String>, private val reader: XMLStreamReader) {
    val parent: String? get() = path.getOrNull(path.size - 2)
    fun attr(name: String): String? = reader.getAttributeValue(null, name)
    fun date(name: String): LocalDate? = attr(name)?.let(LocalDate::parse)
    fun person() = PersonName(attr("Фамилия").orEmpty(), attr("Имя").orEmpty(), attr("Отчество"))
    fun text(): String = reader.elementText.also { path.removeLast() }
}

/** Потоковое чтение и маршрутизация элементов к обработчикам отдельных разделов выписки. */
internal object RegistryXmlReader {
    private val handlers = RegistryIdentityElements.handlers +
        RegistryPersonElements.handlers + RegistryFinancialElements.handlers

    fun read(xml: ByteArray): RegistryExtract {
        val factory = XMLInputFactory.newInstance().apply {
            // Защита от XXE: внешние сущности и DTD запрещены
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        }
        val r = factory.createXMLStreamReader(ByteArrayInputStream(xml))
        val path = ArrayDeque<String>()
        val s = RegistryReadState()
        val address = RegistryAddressElements(s)
        try {
            while (r.hasNext()) {
                when (r.next()) {
                    XMLStreamConstants.START_ELEMENT -> {
                        path.addLast(r.localName)
                        val element = RegistryElement(path, r)
                        if (!address.read(r.localName, element)) handlers[r.localName]?.invoke(element, s)
                    }
                    XMLStreamConstants.END_ELEMENT -> {
                        RegistryPersonElements.end(path, s)
                        path.removeLast()
                    }
                }
            }
        } finally {
            r.close()
        }
        return s.build()
    }

}
