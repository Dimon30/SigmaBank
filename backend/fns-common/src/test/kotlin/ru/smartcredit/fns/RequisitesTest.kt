package ru.smartcredit.fns

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RequisitesTest {

    @Test
    fun `ИНН демо-персон проходят проверку контрольных чисел`() {
        listOf("0199100220", "0199100333", "0199100559", "0199100661", "019910010109", "019910040431")
            .forEach { assertThat(Requisites.isValidInn(it)).describedAs(it).isTrue() }
    }

    @Test
    fun `ИНН с неверной контрольной цифрой отклоняется`() {
        assertThat(Requisites.isValidInn("0199100221")).isFalse()
        assertThat(Requisites.isValidInn("019910010108")).isFalse()
    }

    @Test
    fun `ИНН с префиксом 00 запрещён шаблоном XSD ФНС`() {
        val withZeroPrefix = Requisites.completeInnUl("001234567")
        assertThat(Requisites.isValidInn(withZeroPrefix)).isFalse()
    }

    @Test
    fun `ОГРН и ОГРНИП с корректной контрольной цифрой`() {
        assertThat(Requisites.isValidOgrn("1200110002740")).isTrue()
        assertThat(Requisites.isValidOgrn("323011000002711")).isTrue()
        assertThat(Requisites.isValidOgrn("1200110002741")).isFalse()
    }

    @Test
    fun `дополнение реквизитов контрольными числами`() {
        assertThat(Requisites.completeInnUl("019910022")).isEqualTo("0199100220")
        assertThat(Requisites.completeInnIp("0199100101")).isEqualTo("019910010109")
        assertThat(Requisites.completeOgrn("120011000274")).isEqualTo("1200110002740")
        assertThat(Requisites.completeOgrn("32301100000271")).isEqualTo("323011000002711")
    }

    @Test
    fun `КПП по шаблону XSD`() {
        assertThat(Requisites.isValidKpp("019901001")).isTrue()
        assertThat(Requisites.isValidKpp("009901001")).isFalse()
    }

    @Test
    fun `раздел ОКВЭД по коду`() {
        assertThat(Okved.sectionOf("56.30")).isEqualTo('I')
        assertThat(Okved.sectionOf("25.99")).isEqualTo('C')
        assertThat(Okved.find("62.01")?.name).isEqualTo("Разработка компьютерного программного обеспечения")
    }
}
