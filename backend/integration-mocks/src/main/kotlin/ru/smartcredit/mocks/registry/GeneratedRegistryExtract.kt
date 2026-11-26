package ru.smartcredit.mocks.registry

import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Founder
import ru.smartcredit.fns.PersonName
import ru.smartcredit.fns.RegistryExtract
import ru.smartcredit.fns.RegistrationNumber
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Random

internal object GeneratedRegistryExtract {
    fun create(seed: CompanySeed): RegistryExtract {
        val inn = seed.inn
        val rnd = seed.rnd
        val kind = seed.kind
        val region = seed.region
        val registered = seed.registered
        val activity = seed.activity
        return when (kind) {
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

    }
    private fun person(rnd: Random, female: Boolean): PersonName {
        val (last, first, middle) = if (female) FEMALE else MALE
        return PersonName(last[rnd.nextInt(last.size)], first[rnd.nextInt(first.size)], middle[rnd.nextInt(middle.size)])
    }

    private fun yy(date: LocalDate) = (date.year % 100).toString().padStart(2, '0')
    private fun digits(rnd: Random, n: Int) = (1..n).joinToString("") { rnd.nextInt(10).toString() }
    private fun regionName(code: String) = REGIONS[code] ?: "Субъект Российской Федерации (код $code)"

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
