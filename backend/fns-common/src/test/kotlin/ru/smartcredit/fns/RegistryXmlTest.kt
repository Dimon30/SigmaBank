package ru.smartcredit.fns

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class RegistryXmlTest {

    private val company = RegistryExtract(
        kind = EntityKind.UL,
        inn = "0199100220",
        ogrn = "1200110002740",
        kpp = "019901001",
        fullName = "ОБЩЕСТВО С ОГРАНИЧЕННОЙ ОТВЕТСТВЕННОСТЬЮ \"ПРОФИЛЬ-М\"",
        shortName = "ООО \"ПРОФИЛЬ-М\"",
        registeredAt = LocalDate.of(2020, 3, 17),
        regionCode = "01",
        regionName = "Республика Адыгея",
        locality = "Демоград",
        head = PersonName("МЕТАЛЛОВ", "ИГОРЬ", "ВИКТОРОВИЧ"),
        headTitle = "ГЕНЕРАЛЬНЫЙ ДИРЕКТОР",
        founders = listOf(Founder("МЕТАЛЛОВ ИГОРЬ ВИКТОРОВИЧ", sharePercent = BigDecimal("100"), nominalValue = BigDecimal("500000"))),
        authorizedCapital = BigDecimal("500000"),
        mainActivity = Activity("25.62", "Обработка металлических изделий механическая"),
        extraActivities = listOf(Activity("28.41", "Производство металлообрабатывающего оборудования")),
        taxAuthorityCode = "0199",
        extractDate = LocalDate.of(2026, 10, 21),
    )

    private val entrepreneur = RegistryExtract(
        kind = EntityKind.IP,
        inn = "019910010109",
        ogrn = "323011000002711",
        fullName = "Индивидуальный предприниматель КОФЕЙНИКОВА АННА СЕРГЕЕВНА",
        registeredAt = LocalDate.of(2023, 5, 10),
        head = PersonName("КОФЕЙНИКОВА", "АННА", "СЕРГЕЕВНА"),
        gender = 2,
        mainActivity = Activity("56.30", "Подача напитков"),
        extractDate = LocalDate.of(2026, 10, 21),
    )

    @Test
    fun `выписка ЕГРЮЛ проходит официальную XSD 4_07`() {
        val xml = RegistryXml.write(company)
        assertThat(RegistryXml.validate(xml, EntityKind.UL)).isEmpty()
        assertThat(String(xml, charset("windows-1251"))).startsWith("<?xml version=\"1.0\" encoding=\"windows-1251\"")
    }

    @Test
    fun `выписка ЕГРИП проходит официальную XSD 4_06`() {
        assertThat(RegistryXml.validate(RegistryXml.write(entrepreneur), EntityKind.IP)).isEmpty()
    }

    @Test
    fun `чтение возвращает те же сведения о компании`() {
        val read = RegistryXml.read(RegistryXml.write(company))
        assertThat(read).usingRecursiveComparison()
            .ignoringFields("taxAuthorityName", "status", "statusText")
            .isEqualTo(company)
    }

    @Test
    fun `чтение выписки ИП собирает наименование из ФИО`() {
        val read = RegistryXml.read(RegistryXml.write(entrepreneur))
        assertThat(read.kind).isEqualTo(EntityKind.IP)
        assertThat(read.inn).isEqualTo("019910010109")
        assertThat(read.head?.full).isEqualTo("КОФЕЙНИКОВА АННА СЕРГЕЕВНА")
        assertThat(read.shortName).isEqualTo("ИП КОФЕЙНИКОВА А. С.")
        assertThat(read.mainActivity?.code).isEqualTo("56.30")
        assertThat(read.gender).isEqualTo(2)
    }

    @Test
    fun `ошибки формата находятся валидатором`() {
        val broken = String(RegistryXml.write(company), charset("windows-1251"))
            .replace("ВерсФорм=\"4.07\"", "ВерсФорм=\"9.99\"")
            .toByteArray(charset("windows-1251"))
        assertThat(RegistryXml.validate(broken, EntityKind.UL)).isNotEmpty()
    }

    @Test
    fun `старый адрес учредители и статусы читаются независимо от неизвестных элементов`() {
        val xml = """
            <Файл><Документ><СвЮЛ ИНН="0199100220" ОГРН="1200110002740" КПП="019901001" ДатаОГРН="2020-03-17" ДатаВып="2026-10-21">
              <СвНаимЮЛ НаимЮЛПолн="Тест"/>
              <Неизвестное><СвНаимЮЛ НаимЮЛПолн="Не должно заменить имя"/></Неизвестное>
              <АдресРФ КодРегион="01"><Регион НаимРегион="Адыгея" ТипРегион="Республика"/><Город НаимГород="Первый"/></АдресРФ>
              <СвАдресЮЛ><СвМНЮЛ><Регион>02</Регион><НаимРегион>Другой регион</НаимРегион>
                <НаселенПункт Наим="Не заменяет город"/><ГородСелПоселен Наим="Итоговый город"/>
              </СвМНЮЛ></СвАдресЮЛ>
              <СвУчетНО><СвНО КодНО="0199" НаимНО="Инспекция"/></СвУчетНО>
              <СведДолжнФЛ><СвФЛ Фамилия="ПЕРВЫЙ" Имя="ИВАН"/><СвДолжн НаимДолжн="Директор"/></СведДолжнФЛ>
              <СведДолжнФЛ><СвФЛ Фамилия="ВТОРОЙ" Имя="ИВАН"/><СвДолжн НаимДолжн="Другой"/></СведДолжнФЛ>
              <СвУчредит>
                <УчрЮЛРос><НаимИННЮЛ НаимЮЛПолн="Учредитель ЮЛ" ИНН="0199100333"/>
                  <ДоляУстКап НоминСтоим="120"><РазмерДоли><Процент>25</Процент></РазмерДоли></ДоляУстКап></УчрЮЛРос>
                <УчрФЛ><СвФЛ Фамилия="ФИЗИЧЕСКИЙ" Имя="УЧРЕДИТЕЛЬ"/></УчрФЛ>
              </СвУчредит>
              <СвСтатус><СвСтатус НаимСтатусЮЛ="Ликвидация"/></СвСтатус>
              <СвПрекрЮЛ><СпПрекрЮЛ НаимСпПрекрЮЛ="Прекращено"/></СвПрекрЮЛ>
              <СвСтатус><СвСтатус НаимСтатусЮЛ="Последний текст статуса"/></СвСтатус>
              <СвУстКап СумКап="не число"/>
            </СвЮЛ></Документ></Файл>
        """.trimIndent()
        val read = RegistryXml.read(xml.toByteArray())
        assertThat(read.fullName).isEqualTo("Тест")
        assertThat(read.regionCode).isEqualTo("02")
        assertThat(read.regionName).isEqualTo("Другой регион")
        assertThat(read.locality).isEqualTo("Итоговый город")
        assertThat(read.taxAuthorityCode).isEqualTo("0199")
        assertThat(read.head?.lastName).isEqualTo("ПЕРВЫЙ")
        assertThat(read.headTitle).isEqualTo("Директор")
        assertThat(read.founders).containsExactly(
            Founder("Учредитель ЮЛ", "0199100333", BigDecimal("25"), BigDecimal("120")),
            Founder("ФИЗИЧЕСКИЙ УЧРЕДИТЕЛЬ", null, null, null),
        )
        assertThat(read.status).isEqualTo(EntityStatus.TERMINATED)
        assertThat(read.statusText).isEqualTo("Последний текст статуса")
        assertThat(read.authorizedCapital).isNull()
    }

    @Test
    fun `внешние сущности не обрабатываются`() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><Файл>&e;</Файл>"""
        val result = runCatching { RegistryXml.read(xxe.toByteArray()) }
        assertThat(result.isFailure).isTrue()
    }
}
