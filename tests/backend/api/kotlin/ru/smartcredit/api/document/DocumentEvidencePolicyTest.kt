package ru.smartcredit.api.document

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.ReportUnit
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

class DocumentEvidencePolicyTest {
    private val policy = DocumentEvidencePolicy()
    private val inn = "0199100220"
    private val uploadedAt = OffsetDateTime.parse("2026-01-15T10:00:00Z")

    private fun document(
        year: Int? = 2025,
        revenue: String? = "120000",
        kind: ReportKind = ReportKind.INCOME_STATEMENT,
    ) = StoredDocument(
        id = UUID.randomUUID(), applicationId = UUID.randomUUID(), companyId = UUID.randomUUID(),
        uploadedBy = UUID.randomUUID(), fileName = "отчёт.pdf", contentType = "application/pdf", sizeBytes = 100,
        sha256 = "test", storageKey = "test.pdf", status = DocumentStatus.RECOGNIZED,
        method = RecognitionMethod.PDF_TEXT, kind = kind, docInn = inn, docYear = year, unit = ReportUnit.RUB,
        lines = if (revenue == null) emptyMap() else mapOf(
            (if (kind == ReportKind.INCOME_STATEMENT) "2110" else "113") to BigDecimal(revenue),
        ),
        recognitionMs = 10, error = null, createdAt = uploadedAt,
    )

    private fun evidence(docs: List<StoredDocument>, registeredAt: LocalDate? = null) =
        policy.evidence(docs, inn, registeredAt, 2025)

    private fun checks(
        d: StoredDocument,
        declared: String? = null,
        girbo: String? = null,
        registeredAt: LocalDate? = null,
    ) = policy.checks(d, inn, registeredAt, 2025, declared?.let(::BigDecimal), girbo?.let(::BigDecimal))

    @Test
    fun `выручку подтверждает только распознанный свежий документ с ИНН компании`() {
        val eligible = document()
        val excluded = listOf(
            document().copy(status = DocumentStatus.FAILED),
            document().copy(status = DocumentStatus.UNRECOGNIZED),
            document().copy(docInn = null),
            document().copy(docInn = "019910010109"),
            document(year = 2024),
            document(year = null),
            document(revenue = null),
        )

        assertThat(evidence(emptyList())).isEqualTo(DocumentEvidence(null, false))
        assertThat(evidence(excluded).revenue).isNull()
        assertThat(evidence(excluded + eligible).revenue!!.documentId).isEqualTo(eligible.id)
    }

    @Test
    fun `выбор сначала учитывает отчётный год а затем время загрузки`() {
        val latestUpload = document(year = 2026).copy(createdAt = uploadedAt.plusDays(1))
        val sameYearEarlier = document(year = 2026)
        val olderYearLaterUpload = document(year = 2025).copy(createdAt = uploadedAt.plusDays(2))

        val selected = evidence(listOf(olderYearLaterUpload, sameYearEarlier, latestUpload)).revenue!!

        // Текущее правило допускает любой год не старше последнего завершённого, включая 2026-й.
        assertThat(selected.documentId).isEqualTo(latestUpload.id)
        assertThat(selected.year).isEqualTo(2026)
    }

    @Test
    fun `более поздняя загрузка без выручки не мешает выбрать следующий пригодный документ`() {
        val usable = document()
        val incomplete = document(revenue = null).copy(createdAt = uploadedAt.plusDays(1))

        assertThat(evidence(listOf(incomplete, usable)).revenue!!.documentId).isEqualTo(usable.id)
    }

    @ParameterizedTest
    @EnumSource(DocumentStatus::class)
    fun `чужой ИНН учитывается только у распознанных документов даже если они устарели`(status: DocumentStatus) {
        val foreign = document(year = 2024, revenue = null).copy(docInn = "019910010109", status = status)

        val result = evidence(listOf(foreign))

        assertThat(result.revenue).isNull()
        assertThat(result.innMismatch).isEqualTo(status == DocumentStatus.RECOGNIZED)
        assertThat(evidence(listOf(foreign.copy(docInn = null))).innMismatch).isFalse()
    }

    @Test
    fun `59 дней деятельности недостаточно для подтверждения выручки`() {
        val doc = document()
        val registration = LocalDate.of(2025, 11, 3)

        assertThat(policy.annualize(doc, registration)).isNull()
        assertThat(evidence(listOf(doc), registration).revenue).isNull()
    }

    @ParameterizedTest
    @CsvSource("2025, 365000", "2024, 366000")
    fun `60 дней учитываются включительно а годовой пересчёт учитывает високосность`(year: Int, expected: String) {
        val doc = document(year = year, revenue = "60000", kind = ReportKind.USN_DECLARATION)

        val result = policy.annualize(doc, LocalDate.of(year, 11, 2))!!

        assertThat(result.activeDays).isEqualTo(60)
        assertThat(result.reported).isEqualByComparingTo("60000")
        assertThat(result.amount).isEqualByComparingTo(expected)
        assertThat(result.source).isEqualTo("декларация по УСН за $year г., стр. 113 (в годовом выражении)")
    }

    @Test
    fun `пересчёт округляет половину рубля вверх`() {
        val result = policy.annualize(document(revenue = "6"), LocalDate.of(2025, 11, 2))!!

        assertThat(result.amount).isEqualByComparingTo("37")
    }

    @Test
    fun `без регистрации в отчётном году сумма остаётся без пересчёта`() {
        val doc = document(revenue = "120000.50")

        for (registration in listOf(null, LocalDate.of(2024, 6, 1))) {
            val result = policy.annualize(doc, registration)!!
            assertThat(result.activeDays).isNull()
            assertThat(result.amount).isEqualByComparingTo("120000.50")
            assertThat(result.source).isEqualTo("отчёт о финансовых результатах за 2025 г., стр. 2110")
        }
        assertThat(policy.annualize(doc.copy(docYear = null), null)).isNull()
        assertThat(policy.annualize(doc.copy(lines = emptyMap()), null)).isNull()
    }

    @ParameterizedTest
    @CsvSource("2025, 365", "2024, 366")
    fun `регистрация первого января сохраняет сумму и полное число дней года`(year: Int, days: Int) {
        val result = policy.annualize(document(year = year), LocalDate.of(year, 1, 1))!!

        assertThat(result.activeDays).isEqualTo(days)
        assertThat(result.amount).isEqualByComparingTo("120000")
    }

    @ParameterizedTest
    @CsvSource("85000, true, 15", "115000, true, 15", "115004, true, 15", "115005, false, 15", "84000, false, 16", "116000, false, 16")
    fun `допуск 15 процентов применяется после округления отношения до четырёх знаков`(
        reported: String, matches: Boolean, percent: Int,
    ) {
        val comparison = checks(document(revenue = reported), declared = "100000").last()

        val expectedText = if (matches) "Совпадает с выручкой, указанной в заявке (расхождение $percent%)"
        else "Расходится с выручкой, указанной в заявке на $percent%"
        assertThat(comparison).isEqualTo(DocumentCheck(matches, expectedText))
    }

    @Test
    fun `сверки с заявкой и ГИР БО используют годовую выручку а не сумму неполного года`() {
        val result = checks(
            document(revenue = "60000"), declared = "365000", girbo = "365000",
            registeredAt = LocalDate.of(2025, 11, 2),
        )

        assertThat(result.takeLast(2)).containsExactly(
            DocumentCheck(true, "Совпадает с выручкой, указанной в заявке (расхождение 0%)"),
            DocumentCheck(true, "Совпадает с отчётностью в ГИР БО (стр. 2110) (расхождение 0%)"),
        )
        assertThat(result).anyMatch { it.text.contains("60 дн.") && it.text.contains("в годовом выражении") }
    }

    @Test
    fun `ноль в сравнительных данных даёт справочное сообщение вместо деления на ноль`() {
        val result = checks(document(), declared = "0", girbo = "0")

        assertThat(result.takeLast(2)).containsExactly(
            DocumentCheck(null, "Сравнение с выручкой, указанной в заявке невозможно: там указан ноль"),
            DocumentCheck(null, "Сравнение с отчётностью в ГИР БО (стр. 2110) невозможно: там указан ноль"),
        )
    }

    @Test
    fun `ошибка чтения или нераспознанная форма завершают сверку единственным сообщением`() {
        val failed = document().copy(status = DocumentStatus.FAILED, error = "OCR недоступен")
        assertThat(checks(failed, declared = "100000")).containsExactly(
            DocumentCheck(false, "Файл не удалось прочитать: OCR недоступен"),
        )
        assertThat(checks(failed.copy(error = null))).containsExactly(
            DocumentCheck(false, "Файл не удалось прочитать: неизвестная ошибка"),
        )
        assertThat(checks(document().copy(status = DocumentStatus.UNRECOGNIZED))).containsExactly(
            DocumentCheck(false, "Не нашли в документе выручку и реквизиты. Подойдут отчёт о финансовых результатах " +
                "(ОКУД 0710002) или декларация по УСН (КНД 1152017)"),
        )
    }

    @Test
    fun `без выручки сохраняются только проверки отсутствующих ИНН и года`() {
        val result = checks(document(year = null, revenue = null).copy(docInn = null), declared = "100000")

        assertThat(result).containsExactly(
            DocumentCheck(false, "ИНН в документе не найден"),
            DocumentCheck(false, "Отчётный год не найден"),
        )
    }

    @Test
    fun `чужой ИНН и устаревший период показываются как две отдельные причины`() {
        val result = checks(document(year = 2024).copy(docInn = "019910010109"))

        assertThat(result.take(2)).containsExactly(
            DocumentCheck(false, "ИНН в документе (019910010109) не совпадает с ИНН компании $inn"),
            DocumentCheck(false, "Документ за 2024 год устарел — нужен за 2025 год"),
        )
    }
}
