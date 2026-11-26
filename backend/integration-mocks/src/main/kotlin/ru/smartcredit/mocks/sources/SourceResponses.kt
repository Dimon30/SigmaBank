package ru.smartcredit.mocks.sources

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal
import java.time.LocalDate

// ---------------------------------------------------------------- «Прозрачный бизнес» (ФНС)

/** Открытые сведения о налогоплательщике (п. 1.1 ст. 102 НК РФ) и категория МСП (ст. 4 209-ФЗ). */
data class TaxpayerResponse(
    val inn: String,
    val year: Int,
    val averageHeadcount: Int,
    val taxRegimes: List<String>,
    /** Доходы и расходы по бухгалтерской отчётности — публикуются только для организаций. */
    val income: BigDecimal?,
    val expenses: BigDecimal?,
    val taxesPaid: BigDecimal,
    val arrears: BigDecimal,
    val taxOffencesCount: Int,
    val massAddress: Boolean,
    val massHead: Boolean,
    val unreliableInfo: Boolean,
    val smbCategory: String?,
)

// ---------------------------------------------------------------- ГИР БО

/** Бухгалтерская отчётность: показатели по кодам строк форм 0710001/0710002 (ФСБУ 4/2023). */
data class StatementsResponse(
    val inn: String,
    val year: Int,
    val okudBalance: String = "0710001",
    val okudFinancialResults: String = "0710002",
    val balance: Map<String, BigDecimal>,
    val financialResults: Map<String, BigDecimal>,
)

// ---------------------------------------------------------------- БКИ

data class BkiRequest(val inn: String, val consentDate: LocalDate?, val purpose: String? = null)

data class BkiObligation(
    val type: String,
    val creditor: String,
    val amount: BigDecimal,
    val currency: String = "RUB",
    val openedAt: LocalDate,
    val termMonths: Int,
    val outstanding: BigDecimal,
    val monthlyPayment: BigDecimal,
    val currentOverdue: BigDecimal,
    /** Платёжная дисциплина за 24 месяца: худшая просрочка в днях (0 — без просрочек). */
    val worstOverdueDays24m: Int,
    val status: String,
)

data class BkiSummary(
    val activeObligations: Int,
    val totalOutstanding: BigDecimal,
    val monthlyPayments: BigDecimal,
    val currentOverdue: BigDecimal,
    val worstOverdueDays24m: Int,
)

/** Кредитный отчёт по составу кредитной истории (218-ФЗ, ст. 4): основная и информационная части. */
data class BkiReport(
    val reportId: String,
    val generatedAt: LocalDate,
    val subjectInn: String,
    val subjectName: String,
    val obligations: List<BkiObligation>,
    val summary: BkiSummary,
    val inquiries30d: Int,
    val inquiries180d: Int,
    val rejections180d: Int,
)

// ---------------------------------------------------------------- АБС

data class TurnoverResponse(
    val inn: String,
    @get:JsonProperty("isClient")
    val isClient: Boolean,
    val months: Int,
    val averageMonthlyCredit: BigDecimal?,
    val averageMonthlyDebit: BigDecimal?,
)

