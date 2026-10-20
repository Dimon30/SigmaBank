package ru.smartcredit.fns.reports

import java.math.BigDecimal

/** Вид документа, который клиент прикладывает для подтверждения выручки. */
enum class ReportKind(val title: String) {
    /** Отчёт о финансовых результатах, ОКУД 0710002 (ФСБУ 4/2023, приказ Минфина России от 04.10.2023 № 157н). */
    INCOME_STATEMENT("Отчёт о финансовых результатах"),

    /** Декларация по УСН, форма по КНД 1152017 (приказ ФНС России от 26.11.2025 № ЕД-7-3/1017@). */
    USN_DECLARATION("Декларация по УСН"),
}

/** Единица измерения показателей; код — по ОКЕИ. */
enum class ReportUnit(val okei: String, val title: String, val multiplier: Long) {
    RUB("383", "в рублях", 1),
    THOUSAND("384", "в тыс. рублей", 1_000),
    MILLION("385", "в млн рублей", 1_000_000),
}

/** Коды строк отчёта о финансовых результатах, которые используются в оценке (см. docs/sources.md). */
object IncomeStatementLines {
    const val REVENUE = "2110"
    const val COST_OF_SALES = "2120"
    const val SALES_PROFIT = "2200"
    const val INTEREST_PAYABLE = "2330"
    const val PROFIT_BEFORE_TAX = "2300"
    const val NET_PROFIT = "2400"

    val TITLES = linkedMapOf(
        REVENUE to "Выручка",
        COST_OF_SALES to "Себестоимость продаж",
        SALES_PROFIT to "Прибыль (убыток) от продаж",
        INTEREST_PAYABLE to "Проценты к уплате",
        PROFIT_BEFORE_TAX to "Прибыль (убыток) до налогообложения",
        NET_PROFIT to "Чистая прибыль (убыток)",
    )
}

/**
 * Строки раздела 2.1.1 декларации по УСН (объект налогообложения «доходы»): суммы полученных доходов
 * нарастающим итогом за I квартал, полугодие, девять месяцев и налоговый период; суммы — в рублях.
 */
object UsnLines {
    val INCOME = listOf("110", "111", "112", "113")
    const val INCOME_YEAR = "113"
    val RATE = listOf("120", "121", "122", "123")
    val TAX = listOf("130", "131", "132", "133")
    val PERIODS = listOf("за первый квартал", "за полугодие", "за девять месяцев", "за налоговый период")
}

/** Данные для отчёта о финансовых результатах: значения текущего года в единицах [unit]. */
data class IncomeStatementForm(
    val inn: String,
    val kpp: String?,
    val organization: String,
    val okved: String?,
    val year: Int,
    val unit: ReportUnit,
    /** Код строки → значение; убыток или вычитаемый показатель — отрицательное число. */
    val lines: Map<String, Long>,
)

/** Данные для декларации по УСН с объектом «доходы». */
data class UsnDeclarationForm(
    val inn: String,
    val taxpayer: String,
    val year: Int,
    /** Доходы нарастающим итогом, рубли: строки 110, 111, 112, 113. */
    val incomeCumulative: List<Long>,
    val ratePercent: BigDecimal,
) {
    init {
        require(incomeCumulative.size == 4) { "Нужны доходы за четыре периода: строки 110–113" }
    }
}

/** Что удалось извлечь из текста документа. Суммы — уже в рублях. */
data class ParsedReport(
    val kind: ReportKind?,
    val inn: String?,
    val year: Int?,
    val unit: ReportUnit?,
    /** Код строки → значение в рублях. */
    val lines: Map<String, BigDecimal>,
) {
    /** Выручка (стр. 2110 ОФР) или доходы за налоговый период (стр. 113 декларации по УСН). */
    val revenue: BigDecimal?
        get() = when (kind) {
            ReportKind.INCOME_STATEMENT -> lines[IncomeStatementLines.REVENUE]
            ReportKind.USN_DECLARATION -> lines[UsnLines.INCOME_YEAR]
            null -> null
        }

    val revenueLine: String?
        get() = when (kind) {
            ReportKind.INCOME_STATEMENT -> IncomeStatementLines.REVENUE
            ReportKind.USN_DECLARATION -> UsnLines.INCOME_YEAR
            null -> null
        }

    val netProfit: BigDecimal?
        get() = if (kind == ReportKind.INCOME_STATEMENT) lines[IncomeStatementLines.NET_PROFIT] else null

    /** Документ годится как подтверждение выручки: понятен вид, есть ИНН, год и сумма. */
    val usable: Boolean get() = kind != null && inn != null && year != null && revenue != null
}
