package ru.smartcredit.api.document

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.model.DocumentRevenue
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.fns.reports.UsnLines
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Результат сверки документа: ok = true — совпало, false — расхождение, null — справочная строка. */
data class DocumentCheck(val ok: Boolean?, val text: String)

data class DocumentEvidence(val revenue: DocumentRevenue?, val innMismatch: Boolean)

/** Правила подтверждения выручки и сверки документов на переданном снимке данных, без запросов к БД. */
@Component
class DocumentEvidencePolicy {
    fun evidence(docs: List<StoredDocument>, companyInn: String, registeredAt: LocalDate?, latestYear: Int): DocumentEvidence {
        val recognized = docs.filter { it.status == DocumentStatus.RECOGNIZED }
        val revenue = recognized.filter { it.docInn == companyInn && (it.docYear ?: 0) >= latestYear }
            .sortedWith(compareByDescending<StoredDocument> { it.docYear }.thenByDescending { it.createdAt })
            .firstNotNullOfOrNull { annualize(it, registeredAt) }
        return DocumentEvidence(revenue, recognized.any { it.docInn != null && it.docInn != companyInn })
    }

    /** Пересчёт за неполный отчётный год; допуск документа к оценке проверяется отдельно. */
    fun annualize(d: StoredDocument, registeredAt: LocalDate?): DocumentRevenue? {
        val reported = revenue(d) ?: return null
        val year = d.docYear ?: return null
        val activeDays = if (registeredAt != null && registeredAt.year == year) {
            ChronoUnit.DAYS.between(registeredAt, LocalDate.of(year, 12, 31)).toInt() + 1
        } else null
        if (activeDays != null && activeDays < MIN_ACTIVE_DAYS) return null
        val daysInYear = LocalDate.of(year, 1, 1).lengthOfYear()
        val amount = if (activeDays == null) reported
        else reported.multiply(BigDecimal(daysInYear)).divide(BigDecimal(activeDays), 0, RoundingMode.HALF_UP)
        val source = "${GENITIVE.getValue(d.kind!!)} за $year г., стр. ${revenueLine(d.kind)}" +
            (if (activeDays != null) " (в годовом выражении)" else "")
        return DocumentRevenue(d.id, amount, reported, year, activeDays, source)
    }

    fun checks(
        d: StoredDocument, companyInn: String, registeredAt: LocalDate?, latestYear: Int,
        declared: BigDecimal?, girbo: BigDecimal?,
    ): List<DocumentCheck> = buildList {
        when (d.status) {
            DocumentStatus.UPLOADED, DocumentStatus.PROCESSING -> { add(DocumentCheck(null, "Распознавание ещё выполняется")); return@buildList }
            DocumentStatus.FAILED -> {
                add(DocumentCheck(false, "Файл не удалось прочитать: ${d.error ?: "неизвестная ошибка"}"))
                return@buildList
            }
            DocumentStatus.UNRECOGNIZED -> {
                add(DocumentCheck(false, "Не нашли в документе выручку и реквизиты. Подойдут отчёт о финансовых результатах " +
                    "(ОКУД 0710002) или декларация по УСН (КНД 1152017)"))
                return@buildList
            }
            DocumentStatus.RECOGNIZED -> Unit
        }
        addAll(requisiteChecks(d, companyInn, latestYear))
        val revenue = revenue(d) ?: return@buildList
        add(DocumentCheck(null, "${if (d.kind == ReportKind.USN_DECLARATION) "Доходы" else "Выручка"} по документу: " +
            "${MoneyFormat.rub(revenue)} (стр. ${revenueLine(d.kind!!)})"))
        val annual = annualize(d, registeredAt)
        if (annual?.activeDays != null) {
            add(DocumentCheck(null, "Бизнес зарегистрирован ${registeredAt!!.format(DATE)}: ${MoneyFormat.rub(annual.reported)} " +
                "за ${annual.activeDays} дн. — это ${MoneyFormat.rub(annual.amount)} в годовом выражении"))
        }
        val yearly = annual?.amount ?: revenue
        declared?.let { add(compare(yearly, it, "с выручкой, указанной в заявке")) }
        girbo?.let { add(compare(yearly, it, "с отчётностью в ГИР БО (стр. 2110)")) }
    }

    private fun requisiteChecks(d: StoredDocument, companyInn: String, latestYear: Int): List<DocumentCheck> = buildList {
        when (d.docInn) {
            null -> add(DocumentCheck(false, "ИНН в документе не найден"))
            companyInn -> add(DocumentCheck(true, "ИНН ${d.docInn} совпадает с ИНН компании"))
            else -> add(DocumentCheck(false, "ИНН в документе (${d.docInn}) не совпадает с ИНН компании $companyInn"))
        }
        when {
            d.docYear == null -> add(DocumentCheck(false, "Отчётный год не найден"))
            d.docYear >= latestYear -> add(DocumentCheck(true, "Отчётный период — ${d.docYear} год"))
            else -> add(DocumentCheck(false, "Документ за ${d.docYear} год устарел — нужен за $latestYear год"))
        }
    }

    fun revenue(d: StoredDocument): BigDecimal? = d.kind?.let { d.lines[revenueLine(it)] }

    private fun compare(document: BigDecimal, other: BigDecimal, what: String): DocumentCheck {
        if (other.signum() == 0) return DocumentCheck(null, "Сравнение $what невозможно: там указан ноль")
        val diff = document.subtract(other).abs().divide(other, 4, RoundingMode.HALF_UP)
        val pct = diff.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toPlainString()
        return if (diff <= TOLERANCE) DocumentCheck(true, "Совпадает $what (расхождение $pct%)")
        else DocumentCheck(false, "Расходится $what на $pct%")
    }

    companion object {
        /** Последний завершённый год: в 2026 году это отчётность за 2025-й. */
        fun latestYear(): Int = LocalDate.now().year - 1


        private const val MIN_ACTIVE_DAYS = 60
        private val TOLERANCE = BigDecimal("0.15")
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        private val GENITIVE = mapOf(
            ReportKind.INCOME_STATEMENT to "отчёт о финансовых результатах",
            ReportKind.USN_DECLARATION to "декларация по УСН",
        )

        fun revenueLine(kind: ReportKind): String = when (kind) {
            ReportKind.INCOME_STATEMENT -> IncomeStatementLines.REVENUE
            ReportKind.USN_DECLARATION -> UsnLines.INCOME_YEAR
        }
    }
}
