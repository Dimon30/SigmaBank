package ru.smartcredit.fns.reports

import ru.smartcredit.fns.TaxpayerId
import java.math.BigDecimal

/**
 * Разбор текста документа — из текстового слоя PDF или после OCR. Ищет вид формы, ИНН, год,
 * единицу измерения и значения строк по их кодам. Значение — остаток строки после кода
 * (в формах значения идут одной колонкой), поэтому разрядные пробелы и мелкие артефакты OCR
 * не мешают.
 */
object ReportText {
    private val INCOME_STATEMENT_CODES = IncomeStatementLines.TITLES.keys
    private val USN_CODES = UsnLines.INCOME.toSet()

    fun parse(raw: String): ParsedReport {
        val text = normalize(raw)
        val lower = text.lowercase()
        val kind = kind(lower)
        val unit = unit(lower, kind)
        val codes = when (kind) {
            ReportKind.INCOME_STATEMENT -> INCOME_STATEMENT_CODES
            ReportKind.USN_DECLARATION -> USN_CODES
            null -> emptySet()
        }
        val lines = buildMap {
            text.lines().forEach { line ->
                for (code in codes) {
                    if (containsKey(code)) continue
                    value(line, code)?.let { put(code, it.multiply(BigDecimal(unit!!.multiplier))) }
                }
            }
        }
        return ParsedReport(kind, inn(text), year(lower, kind), unit, lines)
    }

    private fun kind(lower: String): ReportKind? = when {
            "0710002" in lower || "финансовых результатах" in lower -> ReportKind.INCOME_STATEMENT
            "1152017" in lower || "упрощенной системы налогообложения" in lower -> ReportKind.USN_DECLARATION
            else -> null
        }

    private fun unit(lower: String, kind: ReportKind?): ReportUnit? = when (kind) {
            ReportKind.INCOME_STATEMENT -> statementUnit(lower)
            ReportKind.USN_DECLARATION -> ReportUnit.RUB
            null -> null
        }

    private fun statementUnit(lower: String): ReportUnit {
                val unitLine = lower.lines().firstOrNull { "единица измерения" in it }
                return when {
                    unitLine == null -> if ("в млн" in lower) ReportUnit.MILLION else ReportUnit.THOUSAND
                    "млн" in unitLine || "385" in unitLine -> ReportUnit.MILLION
                    "тыс" in unitLine || "384" in unitLine -> ReportUnit.THOUSAND
                    "в рублях" in unitLine || "383" in unitLine -> ReportUnit.RUB
                    else -> ReportUnit.THOUSAND // стандартная единица отчётности
                }
    }

    /** ИНН: после метки «ИНН» (пробелы внутри номера после OCR убираются), иначе любой номер с верной контрольной суммой. */
    fun inn(text: String): String? {
        Regex("ИНН").findAll(text).forEach { m ->
            val digits = text.substring(m.range.last + 1).trimStart(' ', ':', '№', '.')
                .takeWhile { it.isDigit() || it == ' ' }.replace(" ", "")
            listOf(12, 10).forEach { len ->
                if (digits.length >= len && TaxpayerId.isValid(digits.take(len))) return digits.take(len)
            }
        }
        return Regex("(?<!\\d)(\\d{12}|\\d{10})(?!\\d)").findAll(text).map { it.value }.firstOrNull(TaxpayerId::isValid)
    }

    private fun year(lower: String, kind: ReportKind?): Int? {
        val patterns = when (kind) {
            ReportKind.USN_DECLARATION -> listOf(
                "отчетный год\\D{0,12}(20\\d\\d)",
                // OCR может исказить подпись поля, но код налогового периода 34 и год остаются читаемыми.
                "(?:^|\\s)34[^\\d\\r\\n]{0,40}(20\\d\\d)(?!\\d)",
            )
            else -> listOf("за\\s+(20\\d\\d)\\s*г", "за\\s+(20\\d\\d)")
        }
        return patterns.firstNotNullOfOrNull { Regex(it).find(lower)?.groupValues?.get(1)?.toInt() }
    }

    /** Значение строки с кодом [code]: всё, что стоит после кода до конца строки. */
    private fun value(line: String, code: String): BigDecimal? {
        val m = Regex("(?<![\\d.,])$code(?![\\d.,])").find(line) ?: return null
        val rest = line.substring(m.range.last + 1)
            .map { ch -> OCR_DIGITS[ch] ?: ch }.joinToString("")
            .filter { it.isDigit() || it in "()-" }
        if (rest.isEmpty()) return null
        val negative = rest.startsWith("(") || rest.startsWith("-")
        val digits = rest.filter(Char::isDigit)
        if (digits.isEmpty() || digits.length > 15) return null
        return BigDecimal(digits).let { if (negative) it.negate() else it }
    }

    private fun normalize(raw: String) = raw
        .replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
        .replace('ё', 'е').replace('Ё', 'Е')
        .replace('—', '-').replace('–', '-')

    /** Типичные замены OCR в числах: буква «О» вместо нуля и т. п. Применяются только к хвосту строки после кода. */
    private val OCR_DIGITS = mapOf('O' to '0', 'О' to '0', 'o' to '0', 'о' to '0', 'З' to '3', 'l' to '1', 'I' to '1', '|' to ' ')
}
