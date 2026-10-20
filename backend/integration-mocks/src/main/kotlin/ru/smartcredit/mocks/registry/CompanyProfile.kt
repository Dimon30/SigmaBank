package ru.smartcredit.mocks.registry

import ru.smartcredit.fns.RegistryExtract
import java.math.BigDecimal
import java.time.LocalDate

/** Как симулятор ведёт себя для конкретного клиента — чтобы показать отказоустойчивость. */
enum class SourceBehavior { NORMAL, TIMEOUT, ERROR }

/** Показатели бухгалтерской отчётности (коды строк форм 0710001/0710002 по ФСБУ 4/2023), рубли. */
data class Financials(
    val year: Int,
    val revenue: BigDecimal,          // 2110 Выручка
    val costOfSales: BigDecimal,      // 2120 Себестоимость продаж
    val interestPayable: BigDecimal,  // 2330 Проценты к уплате
    val netProfit: BigDecimal,        // 2400 Чистая прибыль (убыток)
    val totalAssets: BigDecimal,      // 1600 Баланс
    val equity: BigDecimal,           // 1300 Капитал и резервы
    val longTermBorrowings: BigDecimal,  // 1410 Заёмные средства (долгосрочные)
    val shortTermBorrowings: BigDecimal, // 1510 Заёмные средства (краткосрочные)
    val payables: BigDecimal,         // 1520 Кредиторская задолженность
)

/** Открытые сведения ФНС («Прозрачный бизнес», п. 1.1 ст. 102 НК РФ). */
data class TaxpayerInfo(
    val employees: Int,
    val taxRegime: String,
    val incomeLastYear: BigDecimal,
    val expensesLastYear: BigDecimal,
    val taxesPaidLastYear: BigDecimal,
    val arrears: BigDecimal,
    val penalties: Int,
    val massAddress: Boolean = false,
    val massHead: Boolean = false,
    val unreliableInfo: Boolean = false,
)

/** Обязательство в кредитной истории (основная часть, 218-ФЗ). */
data class Obligation(
    val kind: String,
    val creditor: String,
    val amount: BigDecimal,
    val openedAt: LocalDate,
    val termMonths: Int,
    val outstanding: BigDecimal,
    val monthlyPayment: BigDecimal,
    val currentOverdue: BigDecimal = BigDecimal.ZERO,
    /** Худшая просрочка за 24 месяца, дней (0 — без просрочек). */
    val worstOverdueDays: Int = 0,
    val closed: Boolean = false,
)

data class CreditHistory(
    val obligations: List<Obligation>,
    val inquiries30d: Int,
    val inquiries180d: Int,
    val rejections180d: Int,
)

/** Всё, что внешние системы «знают» о клиенте. */
data class CompanyProfile(
    val extract: RegistryExtract,
    /** Торговое наименование для демо-панели (в реестрах не указывается). */
    val brand: String?,
    val taxpayer: TaxpayerInfo,
    /** Отчётность в ГИР БО (у ИП нет — они не сдают бухгалтерскую отчётность). */
    val financials: Financials?,
    val creditHistory: CreditHistory,
    /** Среднемесячный оборот по расчётному счёту в банке; null — не клиент банка. */
    val monthlyTurnover: BigDecimal?,
    val bkiBehavior: SourceBehavior = SourceBehavior.NORMAL,
    val demo: Boolean = false,
)
