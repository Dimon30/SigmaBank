package ru.smartcredit.fns

import org.xml.sax.ErrorHandler
import org.xml.sax.SAXParseException
import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.transform.stream.StreamSource
import javax.xml.validation.Schema
import javax.xml.validation.SchemaFactory

/** Валидация по официальным XSD с запретом внешних DTD и схем. */
object RegistryXmlSchemas {
    private const val EGRUL_XSD = "/fns/xsd/VO_RUGF_2_311_26_04_07_01.xsd"
    private const val EGRIP_XSD = "/fns/xsd/VO_RIGF_2_311_27_04_06_01.xsd"
    private val egrulSchema: Schema by lazy { RegistrySchemaLoader.loadSchema(EGRUL_XSD) }
    private val egripSchema: Schema by lazy { RegistrySchemaLoader.loadSchema(EGRIP_XSD) }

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

}

internal object RegistrySchemaLoader {
    fun loadSchema(resource: String): Schema {
        val factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        val stream = requireNotNull(RegistryXmlSchemas::class.java.getResourceAsStream(resource)) { "Нет схемы $resource" }
        return stream.use { factory.newSchema(StreamSource(it)) }
    }
}
