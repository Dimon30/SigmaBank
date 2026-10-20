package ru.smartcredit.mocks.registry

import ru.smartcredit.fns.Activity
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Founder
import ru.smartcredit.fns.Okved
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.RegistryExtract
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Шесть синтетических клиентов — по одному на каждую ветку кредитного процесса.
 * Все названия, ФИО и реквизиты вымышленные; код налогового органа 0199 условный.
 */
object DemoPersonas {
    private const val REGION = "01"
    private const val REGION_NAME = "Республика Адыгея"
    private const val CITY = "Демоград"

    private fun rub(value: Long) = BigDecimal.valueOf(value)
    private fun activity(code: String) = Okved.find(code)!!.let { Activity(it.code, it.name) }

    private fun company(
        inn: String, ogrn: String, name: String, registered: LocalDate, head: PersonName,
        founders: List<Founder>, capital: Long, okved: String, extra: List<String> = emptyList(),
    ) = RegistryExtract(
        kind = EntityKind.UL, inn = inn, ogrn = ogrn, kpp = "019901001",
        fullName = "ОБЩЕСТВО С ОГРАНИЧЕННОЙ ОТВЕТСТВЕННОСТЬЮ \"$name\"", shortName = "ООО \"$name\"",
        registeredAt = registered, regionCode = REGION, regionName = REGION_NAME, locality = CITY,
        head = head, headTitle = "ГЕНЕРАЛЬНЫЙ ДИРЕКТОР", founders = founders, authorizedCapital = rub(capital),
        mainActivity = activity(okved), extraActivities = extra.map(::activity), taxAuthorityCode = "0199",
    )

    private fun entrepreneur(inn: String, ogrnip: String, head: PersonName, gender: Int, registered: LocalDate, okved: String) =
        RegistryExtract(
            kind = EntityKind.IP, inn = inn, ogrn = ogrnip,
            fullName = "Индивидуальный предприниматель ${head.full}",
            shortName = "ИП ${head.lastName} ${head.firstName.first()}. ${head.middleName?.first()}.",
            registeredAt = registered, head = head, headTitle = "Индивидуальный предприниматель", gender = gender,
            mainActivity = activity(okved), taxAuthorityCode = "0199",
        )

    val all: List<CompanyProfile> = listOf(
        // 1. Авто-одобрение: стабильная кофейня, чистая кредитная история, клиент банка
        CompanyProfile(
            extract = entrepreneur("019910010109", "323011000002711", PersonName("КОФЕЙНИКОВА", "АННА", "СЕРГЕЕВНА"), 2,
                LocalDate.of(2023, 5, 10), "56.30"),
            brand = "Кофейня «Демо-Кофе»",
            taxpayer = TaxpayerInfo(6, "УСН", rub(9_600_000), rub(7_900_000), rub(420_000), BigDecimal.ZERO, 0),
            financials = null,
            creditHistory = CreditHistory(
                listOf(Obligation("Кредит на оборудование", "Банк А", rub(800_000), LocalDate.of(2025, 2, 1), 24,
                    rub(380_000), rub(38_000))),
                inquiries30d = 0, inquiries180d = 1, rejections180d = 0,
            ),
            monthlyTurnover = rub(820_000),
            demo = true,
        ),
        // 2. Ручное рассмотрение: сумма выше лимита автоматического решения
        CompanyProfile(
            extract = company("0199100220", "1200110002740", "ДЕМО-МЕТАЛЛ", LocalDate.of(2020, 3, 17),
                PersonName("МЕТАЛЛОВ", "ИГОРЬ", "ВИКТОРОВИЧ"),
                listOf(Founder("МЕТАЛЛОВ ИГОРЬ ВИКТОРОВИЧ", sharePercent = rub(100), nominalValue = rub(500_000))),
                500_000, "25.62", listOf("28.41")),
            brand = "ООО «Демо-Металл»",
            taxpayer = TaxpayerInfo(48, "ОСНО", rub(86_400_000), rub(77_100_000), rub(5_900_000), BigDecimal.ZERO, 0),
            financials = Financials(2025, rub(86_400_000), rub(64_000_000), rub(610_000), rub(7_400_000),
                rub(52_000_000), rub(21_000_000), rub(6_000_000), rub(4_500_000), rub(9_800_000)),
            creditHistory = CreditHistory(
                listOf(
                    Obligation("Кредит на пополнение оборотных средств", "Банк Б", rub(10_000_000), LocalDate.of(2023, 6, 15), 48,
                        rub(5_200_000), rub(310_000)),
                    Obligation("Лизинг оборудования", "Лизинговая компания В", rub(3_000_000), LocalDate.of(2024, 3, 1), 36,
                        rub(1_300_000), rub(95_000)),
                ),
                inquiries30d = 1, inquiries180d = 2, rejections180d = 0,
            ),
            monthlyTurnover = rub(7_200_000),
            demo = true,
        ),
        // 3. Контрпредложение: высокая долговая нагрузка
        CompanyProfile(
            extract = company("0199100333", "1210110004114", "ДЕМО-ТРАНС", LocalDate.of(2021, 8, 2),
                PersonName("ПЕРЕВОЗЧИКОВ", "СЕРГЕЙ", "АНДРЕЕВИЧ"),
                listOf(
                    Founder("ПЕРЕВОЗЧИКОВ СЕРГЕЙ АНДРЕЕВИЧ", sharePercent = rub(60), nominalValue = rub(60_000)),
                    Founder("ГРУЗОВА ОЛЬГА ПЕТРОВНА", sharePercent = rub(40), nominalValue = rub(40_000)),
                ),
                100_000, "49.41", listOf("52.29")),
            brand = "ООО «Демо-Транс»",
            taxpayer = TaxpayerInfo(22, "УСН", rub(31_000_000), rub(28_600_000), rub(1_300_000), BigDecimal.ZERO, 0),
            financials = Financials(2025, rub(31_000_000), rub(25_500_000), rub(1_250_000), rub(1_900_000),
                rub(24_000_000), rub(4_100_000), rub(9_000_000), rub(6_500_000), rub(3_900_000)),
            creditHistory = CreditHistory(
                listOf(
                    Obligation("Лизинг грузовых автомобилей", "Лизинговая компания Г", rub(12_000_000), LocalDate.of(2023, 9, 1), 48,
                        rub(7_100_000), rub(420_000), worstOverdueDays = 12),
                    Obligation("Кредит на пополнение оборотных средств", "Банк Д", rub(6_000_000), LocalDate.of(2024, 11, 20), 24,
                        rub(3_900_000), rub(330_000)),
                    Obligation("Овердрафт", "Банк Е", rub(2_500_000), LocalDate.of(2025, 4, 1), 12,
                        rub(2_100_000), rub(200_000)),
                ),
                inquiries30d = 4, inquiries180d = 7, rejections180d = 2,
            ),
            monthlyTurnover = rub(2_400_000),
            demo = true,
        ),
        // 4. Запрос документов: молодой бизнес без отчётности, заявленная выручка выше данных ФНС за неполный год
        CompanyProfile(
            extract = entrepreneur("019910040431", "325011000010840", PersonName("ТОРГОВЦЕВ", "МАКСИМ", "ОЛЕГОВИЧ"), 1,
                LocalDate.of(2025, 9, 15), "47.71"),
            brand = "Магазин одежды «Демо-Маркет»",
            taxpayer = TaxpayerInfo(4, "УСН", rub(3_900_000), rub(3_300_000), rub(117_000), BigDecimal.ZERO, 0),
            financials = null,
            creditHistory = CreditHistory(emptyList(), inquiries30d = 1, inquiries180d = 2, rejections180d = 0),
            monthlyTurnover = null,
            demo = true,
        ),
        // 5. Отказ: просрочка 90+ дней и текущая просроченная задолженность, недоимка по налогам
        CompanyProfile(
            extract = company("0199100559", "1190110006855", "ДЕМО-СТРОЙ", LocalDate.of(2019, 11, 20),
                PersonName("СТРОИТЕЛЕВ", "ПАВЕЛ", "НИКОЛАЕВИЧ"),
                listOf(Founder("СТРОИТЕЛЕВ ПАВЕЛ НИКОЛАЕВИЧ", sharePercent = rub(100), nominalValue = rub(10_000))),
                10_000, "43.21", listOf("41.20")),
            brand = "ООО «Демо-Строй»",
            taxpayer = TaxpayerInfo(35, "ОСНО", rub(58_000_000), rub(57_400_000), rub(2_100_000), rub(840_000), 2),
            financials = Financials(2025, rub(58_000_000), rub(51_000_000), rub(2_900_000), rub(600_000),
                rub(41_000_000), rub(3_200_000), rub(14_000_000), rub(11_000_000), rub(12_600_000)),
            creditHistory = CreditHistory(
                listOf(
                    Obligation("Кредит на исполнение контракта", "Банк Ж", rub(15_000_000), LocalDate.of(2024, 5, 10), 24,
                        rub(8_400_000), rub(720_000), currentOverdue = rub(1_150_000), worstOverdueDays = 97),
                ),
                inquiries30d = 5, inquiries180d = 11, rejections180d = 4,
            ),
            monthlyTurnover = null,
            demo = true,
        ),
        // 6. Ручное рассмотрение по сбою: бюро кредитных историй не отвечает
        CompanyProfile(
            extract = company("0199100661", "1220110008227", "ДЕМО-СОФТ", LocalDate.of(2022, 2, 8),
                PersonName("ПРОГРАММИСТОВА", "ЕЛЕНА", "ИГОРЕВНА"),
                listOf(
                    Founder("ПРОГРАММИСТОВА ЕЛЕНА ИГОРЕВНА", sharePercent = rub(50), nominalValue = rub(10_000)),
                    Founder("КОДОВ АРТЁМ ДМИТРИЕВИЧ", sharePercent = rub(50), nominalValue = rub(10_000)),
                ),
                20_000, "62.01", listOf("63.11")),
            brand = "ООО «Демо-Софт»",
            taxpayer = TaxpayerInfo(18, "УСН", rub(42_000_000), rub(33_500_000), rub(2_520_000), BigDecimal.ZERO, 0),
            financials = Financials(2025, rub(42_000_000), rub(27_000_000), rub(90_000), rub(6_800_000),
                rub(19_000_000), rub(11_500_000), BigDecimal.ZERO, rub(900_000), rub(2_300_000)),
            creditHistory = CreditHistory(emptyList(), inquiries30d = 0, inquiries180d = 1, rejections180d = 0),
            monthlyTurnover = rub(3_100_000),
            bkiBehavior = SourceBehavior.TIMEOUT,
            demo = true,
        ),
    )

    private val byInn = all.associateBy { it.extract.inn }

    fun find(inn: String): CompanyProfile? = byInn[inn]
}
