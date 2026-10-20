package ru.smartcredit.fns

/** Вид лица по реестру: юридическое лицо (ЕГРЮЛ) или индивидуальный предприниматель (ЕГРИП). */
enum class EntityKind { UL, IP }

/**
 * Реквизиты налогоплательщика: структура и контрольные числа ИНН, ОГРН, ОГРНИП, КПП.
 *
 * Дополнительно соблюдаются шаблоны XSD ФНС (ИННЮЛТип, ИННФЛТип, КППТип): первые две цифры не «00».
 */
object Requisites {
    private val INN_WEIGHTS_10 = intArrayOf(2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN_WEIGHTS_11 = intArrayOf(7, 2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN_WEIGHTS_12 = intArrayOf(3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8)

    private val XSD_PREFIX = Regex("([0-9][1-9]|[1-9][0-9]).*")
    private val KPP = Regex("([0-9][1-9]|[1-9][0-9])[0-9]{2}[0-9A-F]{2}[0-9]{3}")

    fun kindOf(inn: String): EntityKind? = when (inn.length) {
        10 -> EntityKind.UL
        12 -> EntityKind.IP
        else -> null
    }

    fun isValidInn(inn: String): Boolean {
        if (!inn.all(Char::isDigit) || !XSD_PREFIX.matches(inn)) return false
        return when (inn.length) {
            10 -> innCheckDigit(inn, INN_WEIGHTS_10) == inn[9].digitToInt()
            12 -> innCheckDigit(inn, INN_WEIGHTS_11) == inn[10].digitToInt() &&
                innCheckDigit(inn, INN_WEIGHTS_12) == inn[11].digitToInt()
            else -> false
        }
    }

    fun isValidOgrn(ogrn: String): Boolean {
        if (!ogrn.all(Char::isDigit)) return false
        return when (ogrn.length) {
            13 -> (ogrn.take(12).toLong() % 11 % 10).toInt() == ogrn[12].digitToInt()
            15 -> (ogrn.take(14).toLong() % 13 % 10).toInt() == ogrn[14].digitToInt()
            else -> false
        }
    }

    fun isValidKpp(kpp: String): Boolean = KPP.matches(kpp)

    /** ИНН юрлица из 9 первых цифр (код налогового органа + номер записи). */
    fun completeInnUl(first9: String): String {
        require(first9.length == 9 && first9.all(Char::isDigit))
        return first9 + innCheckDigit(first9, INN_WEIGHTS_10)
    }

    /** ИНН физлица/ИП из 10 первых цифр. */
    fun completeInnIp(first10: String): String {
        require(first10.length == 10 && first10.all(Char::isDigit))
        val n11 = first10 + innCheckDigit(first10, INN_WEIGHTS_11)
        return n11 + innCheckDigit(n11, INN_WEIGHTS_12)
    }

    /** ОГРН (13 цифр) или ОГРНИП (15 цифр) по первым 12 или 14 цифрам. */
    fun completeOgrn(body: String): String = when (body.length) {
        12 -> body + body.toLong() % 11 % 10
        14 -> body + body.toLong() % 13 % 10
        else -> throw IllegalArgumentException("ОГРН: ожидается 12 или 14 цифр без контрольной")
    }

    private fun innCheckDigit(digits: String, weights: IntArray): Int =
        weights.indices.sumOf { digits[it].digitToInt() * weights[it] } % 11 % 10
}
