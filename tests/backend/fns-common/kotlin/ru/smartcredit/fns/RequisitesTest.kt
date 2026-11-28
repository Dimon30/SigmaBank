package ru.smartcredit.fns

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class RequisitesTest {

    @Test
    fun `ИНН демо-персон проходят проверку контрольных чисел`() {
        listOf("0199100220", "0199100333", "0199100559", "0199100661", "019910010109", "019910040431")
            .forEach { assertThat(TaxpayerId.isValid(it)).describedAs(it).isTrue() }
    }

    @Test
    fun `ИНН с неверной контрольной цифрой отклоняется`() {
        assertThat(TaxpayerId.isValid("0199100221")).isFalse()
        assertThat(TaxpayerId.isValid("019910010108")).isFalse()
    }

    @Test
    fun `ИНН с префиксом 00 запрещён шаблоном XSD ФНС`() {
        val withZeroPrefix = TaxpayerId.completeCompany("001234567")
        assertThat(TaxpayerId.isValid(withZeroPrefix)).isFalse()
    }

    @Test
    fun `ОГРН и ОГРНИП с корректной контрольной цифрой`() {
        assertThat(RegistrationNumber.isValid("1200110002740")).isTrue()
        assertThat(RegistrationNumber.isValid("323011000002711")).isTrue()
        assertThat(RegistrationNumber.isValid("1200110002741")).isFalse()
    }

    @Test
    fun `дополнение реквизитов контрольными числами`() {
        assertThat(TaxpayerId.completeCompany("019910022")).isEqualTo("0199100220")
        assertThat(TaxpayerId.completeEntrepreneur("0199100101")).isEqualTo("019910010109")
        assertThat(RegistrationNumber.complete("120011000274")).isEqualTo("1200110002740")
        assertThat(RegistrationNumber.complete("32301100000271")).isEqualTo("323011000002711")
    }

    @Test
    fun `КПП по шаблону XSD`() {
        assertThat(TaxRegistrationCode.isValid("019901001")).isTrue()
        assertThat(TaxRegistrationCode.isValid("009901001")).isFalse()
    }

    @Test
    fun `проверка некорректных реквизитов возвращает false без ошибок расчёта`() {
        for (value in listOf("", "123", "01991002200", "019910022A", "01991001010A", " 0199100220")) {
            assertThat(TaxpayerId.isValid(value)).describedAs(value).isFalse()
        }
        for (value in listOf("", "123", "120011000274", "120011000274A", "323011000002710", "32301100000271A")) {
            assertThat(RegistrationNumber.isValid(value)).describedAs(value).isFalse()
        }
        for (value in listOf("", "123", "01990100A", "009901001", "0199ZZ001")) {
            assertThat(TaxRegistrationCode.isValid(value)).describedAs(value).isFalse()
        }
        assertThat(TaxRegistrationCode.isValid("0199AF001")).isTrue()
    }

    @Test
    fun `дополнение регистрационного номера сохраняет проверку длины и формулу`() {
        for (body in listOf("120011000274", "32301100000271", "999999999999", "99999999999999")) {
            val number = RegistrationNumber.complete(body)
            assertThat(RegistrationNumber.isValid(number)).isTrue()
            assertThat(RegistrationNumber.isValid(number.dropLast(1) + (number.last().digitToInt() + 1) % 10)).isFalse()
        }
        for (body in listOf("", "123", "1234567890123")) {
            assertThatThrownBy { RegistrationNumber.complete(body) }.isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("ОГРН: ожидается 12 или 14 цифр без контрольной")
        }
    }

    @Test
    fun `вид лица определяется по длине отдельно от проверки контрольных цифр`() {
        assertThat(TaxpayerId.kindOf("0199100221")).isEqualTo(EntityKind.UL)
        assertThat(TaxpayerId.kindOf("019910010108")).isEqualTo(EntityKind.IP)
        assertThat(TaxpayerId.kindOf("123")).isNull()
    }

    @Test
    fun `раздел ОКВЭД по коду`() {
        assertThat(Okved.sectionOf("56.30")).isEqualTo('I')
        assertThat(Okved.sectionOf("25.99")).isEqualTo('C')
        assertThat(Okved.find("62.01")?.name).isEqualTo("Разработка компьютерного программного обеспечения")
    }
}
