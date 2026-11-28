package ru.smartcredit.api.document

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportUnit
import java.io.IOException

class ReportRecognitionTest {
    private val recognizer = mockk<DocumentRecognizer>()
    private val service = ReportRecognitionService(recognizer)
    private val bytes = byteArrayOf(1, 2, 3)

    @ParameterizedTest
    @EnumSource(RecognitionMethod::class)
    fun `отчётность распознаётся из текста PDF и OCR с сохранением сумм и реквизитов`(method: RecognitionMethod) {
        every { recognizer.recognize(bytes, FileType.PDF) } returns Recognition(method, """
            Отчет о финансовых результатах
            за 2025 г.
            ИНН 0199100220
            Единица измерения: в тыс. рублей (ОКЕИ 384)
            Выручка 2110 86 400
            Чистая прибыль 2400 7 400
        """.trimIndent(), 125)

        val result = service.recognize(bytes, FileType.PDF)

        assertThat(result.status).isEqualTo(DocumentStatus.RECOGNIZED)
        assertThat(result.method).isEqualTo(method)
        assertThat(result.millis).isEqualTo(125)
        assertThat(result.error).isNull()
        val parsed = result.parsed!!
        assertThat(parsed.kind).isEqualTo(ReportKind.INCOME_STATEMENT)
        assertThat(parsed.inn).isEqualTo("0199100220")
        assertThat(parsed.year).isEqualTo(2025)
        assertThat(parsed.unit).isEqualTo(ReportUnit.THOUSAND)
        assertThat(parsed.revenue).isEqualByComparingTo("86400000")
        assertThat(parsed.netProfit).isEqualByComparingTo("7400000")
    }

    @Test
    fun `нулевая выручка без ИНН и года распознана но ещё не пригодна для кредитной оценки`() {
        every { recognizer.recognize(bytes, FileType.PNG) } returns Recognition(
            RecognitionMethod.OCR, "Отчет о финансовых результатах\nВыручка 2110 0", 90,
        )

        val result = service.recognize(bytes, FileType.PNG)

        assertThat(result.status).isEqualTo(DocumentStatus.RECOGNIZED)
        val parsed = result.parsed!!
        assertThat(parsed.revenue).isEqualByComparingTo("0")
        assertThat(parsed.inn).isNull()
        assertThat(parsed.year).isNull()
        assertThat(parsed.usable).isFalse()
    }

    @Test
    fun `форма без выручки сохраняет частично распознанные реквизиты`() {
        every { recognizer.recognize(bytes, FileType.PDF) } returns Recognition(
            RecognitionMethod.PDF_TEXT, "Отчет о финансовых результатах\nза 2025 г.\nИНН 0199100220", 10,
        )

        val result = service.recognize(bytes, FileType.PDF)

        assertThat(result.status).isEqualTo(DocumentStatus.UNRECOGNIZED)
        assertThat(result.method).isEqualTo(RecognitionMethod.PDF_TEXT)
        assertThat(result.millis).isEqualTo(10)
        assertThat(result.error).isNull()
        val parsed = result.parsed!!
        assertThat(parsed.kind).isEqualTo(ReportKind.INCOME_STATEMENT)
        assertThat(parsed.inn).isEqualTo("0199100220")
        assertThat(parsed.year).isEqualTo(2025)
        assertThat(parsed.revenue).isNull()
    }

    @Test
    fun `другой вид документа не считается ошибкой чтения`() {
        every { recognizer.recognize(bytes, FileType.JPEG) } returns Recognition(
            RecognitionMethod.OCR, "Счёт на оплату № 15\nИтого 120 000", 70,
        )

        val result = service.recognize(bytes, FileType.JPEG)

        assertThat(result.status).isEqualTo(DocumentStatus.UNRECOGNIZED)
        assertThat(result.method).isEqualTo(RecognitionMethod.OCR)
        assertThat(result.millis).isEqualTo(70)
        assertThat(result.parsed!!.kind).isNull()
        assertThat(result.error).isNull()
    }

    @Test
    fun `ошибка OCR сохраняется как понятная причина неудачного распознавания`() {
        every { recognizer.recognize(bytes, FileType.PNG) } throws RecognitionException("Распознавание изображений недоступно на сервере")

        val result = service.recognize(bytes, FileType.PNG)

        assertThat(result).isEqualTo(RecognitionOutcome(
            DocumentStatus.FAILED, null, null, null, "Распознавание изображений недоступно на сервере",
        ))
    }

    @Test
    fun `повреждённый PDF получает понятную ошибку без технических подробностей`() {
        every { recognizer.recognize(bytes, FileType.PDF) } throws IOException("PDF parser details")

        val result = service.recognize(bytes, FileType.PDF)

        assertThat(result).isEqualTo(RecognitionOutcome(
            DocumentStatus.FAILED, null, null, null, "файл повреждён или защищён паролем",
        ))
    }

    @Test
    fun `неожиданная ошибка не маскируется под нераспознанный документ`() {
        every { recognizer.recognize(bytes, FileType.PDF) } throws IllegalStateException("unexpected")

        assertThatThrownBy { service.recognize(bytes, FileType.PDF) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("unexpected")
    }
}
