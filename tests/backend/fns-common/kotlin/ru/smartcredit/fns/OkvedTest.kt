package ru.smartcredit.fns

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class OkvedTest {
    @ParameterizedTest
    @CsvSource(
        "01.99,A", "03.99,A", "10.99,C", "33.99,C", "41.99,F", "43.99,F",
        "45.99,G", "47.99,G", "49.99,H", "53.99,H", "55.99,I", "56.99,I",
        "58.99,J", "63.99,J", "68.99,L", "69.99,M", "75.99,M", "85.99,P",
        "86.99,Q", "88.99,Q", "94.99,S", "96.99,S",
        "'',NULL", "xx,NULL", "00.99,NULL", "04.99,NULL", "09.99,NULL", "34.99,NULL",
        "40.99,NULL", "44.99,NULL", "48.99,NULL", "54.99,NULL", "57.99,NULL",
        "64.99,NULL", "67.99,NULL", "76.99,NULL", "84.99,NULL", "89.99,NULL",
        "93.99,NULL", "97.99,NULL", "99.99,NULL",
        nullValues = ["NULL"],
    )
    fun `неизвестный подкод получает только поддерживаемый раздел по классу`(code: String, section: Char?) {
        assertThat(Okved.sectionOf(code)).isEqualTo(section)
    }
}
