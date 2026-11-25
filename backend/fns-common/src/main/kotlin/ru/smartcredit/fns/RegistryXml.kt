package ru.smartcredit.fns

/** Выписки ЕГРЮЛ 4.07 и ЕГРИП 4.06: запись, потоковое чтение и проверка официальных XSD. */
object RegistryXml {
    const val EGRUL_FORMAT_VERSION = "4.07"
    const val EGRIP_FORMAT_VERSION = "4.06"

    fun write(extract: RegistryExtract): ByteArray = RegistryXmlWriter.write(extract)
    fun read(xml: ByteArray): RegistryExtract = RegistryXmlReader.read(xml)
    fun validate(xml: ByteArray, kind: EntityKind): List<String> = RegistryXmlSchemas.validate(xml, kind)
}
