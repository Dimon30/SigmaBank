package ru.smartcredit.mocks.registry

import org.springframework.stereotype.Component
import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Founder
import ru.smartcredit.fns.Okved
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.RegistrationNumber
import ru.smartcredit.fns.TaxpayerId
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Random
import java.util.zip.CRC32

/**
 * Источник «правды» симулятора: демо-персоны плюс детерминированный генератор для любого другого ИНН.
 * Один и тот же ИНН всегда даёт одни и те же сведения во всех симулируемых системах.
 */
@Component
class CompanyRegistry {

    fun find(inn: String): CompanyProfile? {
        if (!TaxpayerId.isValid(inn)) return null
        return DemoPersonas.find(inn) ?: generate(inn)
    }

    private fun generate(inn: String): CompanyProfile {
        val rnd = Random(CRC32().apply { update(inn.toByteArray()) }.value)
        val kind = TaxpayerId.kindOf(inn)!!
        val region = inn.take(2)
        // Опорная дата фиксирована, чтобы сведения не «плыли» со временем
        val registered = BASE_DATE.minusDays(400L + rnd.nextInt(4_000))
        val okved = Okved.all[rnd.nextInt(Okved.all.size)]
        val activity = Activity(okved.code, okved.name)
        val employees = 1 + (rnd.nextDouble().let { it * it } * 120).toInt()
        val revenue = mln(employees * (1.2 + rnd.nextDouble() * 2.8))
        val margin = 0.02 + rnd.nextDouble() * 0.12
        val netProfit = revenue.multiply(BigDecimal.valueOf(margin)).setScale(0, RoundingMode.HALF_UP)

        val extract = when (kind) {
            EntityKind.UL -> {
                val head = person(rnd, rnd.nextBoolean())
                val word = WORDS[rnd.nextInt(WORDS.size)] + SUFFIXES[rnd.nextInt(SUFFIXES.size)]
                val capital = listOf(10_000L, 20_000L, 50_000L, 100_000L, 500_000L)[rnd.nextInt(5)]
                RegistryExtract(
                    kind = kind, inn = inn,
                    ogrn = RegistrationNumber.complete("1" + yy(registered) + region + digits(rnd, 7)),
                    kpp = inn.take(4) + "01001",
                    fullName = "ОБЩЕСТВО С ОГРАНИЧЕННОЙ ОТВЕТСТВЕННОСТЬЮ \"$word\"",
                    shortName = "ООО \"$word\"",
                    registeredAt = registered, regionCode = region, regionName = regionName(region),
                    locality = CITIES[region], head = head, headTitle = "ГЕНЕРАЛЬНЫЙ ДИРЕКТОР",
                    founders = listOf(Founder(head.full, sharePercent = BigDecimal(100), nominalValue = BigDecimal(capital))),
                    authorizedCapital = BigDecimal(capital), mainActivity = activity, taxAuthorityCode = inn.take(4),
                )
            }
            EntityKind.IP -> {
                val female = rnd.nextBoolean()
                val head = person(rnd, female)
                RegistryExtract(
                    kind = kind, inn = inn,
                    ogrn = RegistrationNumber.complete("3" + yy(registered) + region + digits(rnd, 9)),
                    fullName = "Индивидуальный предприниматель ${head.full}",
                    shortName = "ИП ${head.lastName} ${head.firstName.first()}. ${head.middleName?.first()}.",
                    registeredAt = registered, head = head, headTitle = "Индивидуальный предприниматель",
                    gender = if (female) 2 else 1, mainActivity = activity, taxAuthorityCode = inn.take(4),
                )
            }
        }

        val financials = if (kind == EntityKind.UL) {
            val assets = revenue.multiply(BigDecimal.valueOf(0.4 + rnd.nextDouble() * 0.6)).setScale(0, RoundingMode.HALF_UP)
            val borrowings = assets.multiply(BigDecimal.valueOf(rnd.nextDouble() * 0.5)).setScale(0, RoundingMode.HALF_UP)
            Financials(
                year = 2025, revenue = revenue,
                costOfSales = revenue.multiply(BigDecimal.valueOf(0.6 + rnd.nextDouble() * 0.25)).setScale(0, RoundingMode.HALF_UP),
                interestPayable = borrowings.multiply(BigDecimal.valueOf(0.17)).setScale(0, RoundingMode.HALF_UP),
                netProfit = netProfit, totalAssets = assets,
                equity = assets.subtract(borrowings).multiply(BigDecimal.valueOf(0.6)).setScale(0, RoundingMode.HALF_UP),
                longTermBorrowings = borrowings.multiply(BigDecimal.valueOf(0.6)).setScale(0, RoundingMode.HALF_UP),
                shortTermBorrowings = borrowings.multiply(BigDecimal.valueOf(0.4)).setScale(0, RoundingMode.HALF_UP),
                payables = assets.multiply(BigDecimal.valueOf(0.15)).setScale(0, RoundingMode.HALF_UP),
            )
        } else null

        return CompanyProfile(
            extract = extract,
            brand = null,
            taxpayer = TaxpayerInfo(
                employees = employees,
                taxRegime = if (kind == EntityKind.IP || revenue < mln(200.0)) "УСН" else "ОСНО",
                incomeLastYear = revenue,
                expensesLastYear = revenue.subtract(netProfit),
                taxesPaidLastYear = revenue.multiply(BigDecimal.valueOf(0.04)).setScale(0, RoundingMode.HALF_UP),
                arrears = if (rnd.nextInt(100) < 7) BigDecimal(50_000 + rnd.nextInt(500_000)) else BigDecimal.ZERO,
                penalties = if (rnd.nextInt(100) < 10) 1 else 0,
                massAddress = rnd.nextInt(100) < 3,
            ),
            financials = financials,
            creditHistory = history(rnd, revenue),
            monthlyTurnover = if (rnd.nextInt(100) < 60) revenue.divide(BigDecimal(15), 0, RoundingMode.HALF_UP) else null,
        )
    }

    private fun history(rnd: Random, revenue: BigDecimal): CreditHistory {
        val count = rnd.nextInt(4)
        val roll = rnd.nextInt(100)
        val worst = when {
            roll < 80 -> 0
            roll < 92 -> 1 + rnd.nextInt(29)
            roll < 97 -> 30 + rnd.nextInt(60)
            else -> 90 + rnd.nextInt(60)
        }
        val obligations = (0 until count).map { i ->
            val amount = revenue.multiply(BigDecimal.valueOf(0.05 + rnd.nextDouble() * 0.25)).setScale(-4, RoundingMode.HALF_UP)
            val term = listOf(12, 24, 36, 48)[rnd.nextInt(4)]
            Obligation(
                kind = listOf("Кредит на пополнение оборотных средств", "Кредит на оборудование", "Лизинг", "Овердрафт")[rnd.nextInt(4)],
                creditor = "Банк ${"АБВГДЕЖЗИК"[rnd.nextInt(10)]}",
                amount = amount,
                openedAt = BASE_DATE.minusDays(60L + rnd.nextInt(700)),
                termMonths = term,
                outstanding = amount.multiply(BigDecimal.valueOf(0.2 + rnd.nextDouble() * 0.7)).setScale(0, RoundingMode.HALF_UP),
                monthlyPayment = amount.divide(BigDecimal(term), 0, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(1.1)).setScale(0, RoundingMode.HALF_UP),
                currentOverdue = if (i == 0 && worst >= 90) amount.multiply(BigDecimal.valueOf(0.1)).setScale(0, RoundingMode.HALF_UP) else BigDecimal.ZERO,
                worstOverdueDays = if (i == 0) worst else 0,
            )
        }
        return CreditHistory(obligations, rnd.nextInt(3), rnd.nextInt(6), if (worst > 30) 1 else 0)
    }

    private fun person(rnd: Random, female: Boolean): PersonName {
        val (last, first, middle) = if (female) FEMALE else MALE
        return PersonName(last[rnd.nextInt(last.size)], first[rnd.nextInt(first.size)], middle[rnd.nextInt(middle.size)])
    }

    private fun yy(date: LocalDate) = (date.year % 100).toString().padStart(2, '0')
    private fun digits(rnd: Random, n: Int) = (1..n).joinToString("") { rnd.nextInt(10).toString() }
    private fun mln(value: Double) = BigDecimal.valueOf(value * 1_000_000).setScale(-4, RoundingMode.HALF_UP).setScale(0)

    private fun regionName(code: String) = REGIONS[code] ?: "Субъект Российской Федерации (код $code)"

    companion object {
        private val BASE_DATE: LocalDate = LocalDate.of(2026, 1, 1)
        private val WORDS = listOf("ВЕКТОР", "ГРАНИТ", "СФЕРА", "РЕСУРС", "ПРОФИЛЬ", "СЕРВИС", "ОПОРА", "ОРИЕНТ",
            "ЛОГИСТИКА", "ТЕХНО", "АГРО", "СТРОЙ", "МАСТЕР", "ГОРИЗОНТ", "ЛИДЕР", "ПРОЕКТ")
        private val SUFFIXES = listOf("", " ПЛЮС", "-СЕРВИС", " ГРУПП", "-ТРЕЙД", " ИНВЕСТ")
        private val MALE = Triple(
            listOf("ВОРОНОВ", "ЛЕБЕДЕВ", "КОЗЛОВ", "НОВИКОВ", "МОРОЗОВ", "СОКОЛОВ", "ПАВЛОВ", "ГУСЕВ"),
            listOf("АЛЕКСЕЙ", "ДМИТРИЙ", "СЕРГЕЙ", "АНДРЕЙ", "ПАВЕЛ", "НИКОЛАЙ"),
            listOf("ИВАНОВИЧ", "ПЕТРОВИЧ", "СЕРГЕЕВИЧ", "АНДРЕЕВИЧ", "ОЛЕГОВИЧ"),
        )
        private val FEMALE = Triple(
            listOf("ВОРОНОВА", "ЛЕБЕДЕВА", "КОЗЛОВА", "НОВИКОВА", "МОРОЗОВА", "СОКОЛОВА", "ПАВЛОВА", "ГУСЕВА"),
            listOf("ЕЛЕНА", "ОЛЬГА", "МАРИЯ", "АННА", "ИРИНА", "НАТАЛЬЯ"),
            listOf("ИВАНОВНА", "ПЕТРОВНА", "СЕРГЕЕВНА", "АНДРЕЕВНА", "ОЛЕГОВНА"),
        )
        /** Административные центры регионов — для адреса в выписке. */
        private val CITIES = mapOf(
            "01" to "Майкоп", "02" to "Уфа", "16" to "Казань", "23" to "Краснодар", "24" to "Красноярск",
            "25" to "Владивосток", "36" to "Воронеж", "50" to "Красногорск", "52" to "Нижний Новгород",
            "54" to "Новосибирск", "61" to "Ростов-на-Дону", "63" to "Самара", "66" to "Екатеринбург",
            "74" to "Челябинск", "77" to "Москва", "78" to "Санкт-Петербург",
        )
        private val REGIONS = mapOf(
            "01" to "Республика Адыгея", "02" to "Республика Башкортостан", "16" to "Республика Татарстан",
            "23" to "Краснодарский край", "24" to "Красноярский край", "25" to "Приморский край",
            "36" to "Воронежская область", "50" to "Московская область", "52" to "Нижегородская область",
            "54" to "Новосибирская область", "61" to "Ростовская область", "63" to "Самарская область",
            "66" to "Свердловская область", "74" to "Челябинская область", "77" to "Город Москва",
            "78" to "Город Санкт-Петербург",
        )
    }
}
