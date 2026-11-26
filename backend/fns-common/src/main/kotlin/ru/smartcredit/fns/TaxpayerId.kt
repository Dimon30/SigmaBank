package ru.smartcredit.fns

/** ИНН: вид лица по длине, контрольные цифры и ограничения префикса XSD ФНС. */
object TaxpayerId {
    private val INN_WEIGHTS_10 = intArrayOf(2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN_WEIGHTS_11 = intArrayOf(7, 2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN_WEIGHTS_12 = intArrayOf(3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8)

    private val XSD_PREFIX = Regex("([0-9][1-9]|[1-9][0-9]).*")
    fun kindOf(inn: String): EntityKind? = when (inn.length) {
        10 -> EntityKind.UL
        12 -> EntityKind.IP
        else -> null
    }

    fun isValid(inn: String): Boolean {
        if (!inn.all(Char::isDigit) || !XSD_PREFIX.matches(inn)) return false
        return when (kindOf(inn)) {
            EntityKind.UL -> innCheckDigit(inn, INN_WEIGHTS_10) == inn[9].digitToInt()
            EntityKind.IP -> innCheckDigit(inn, INN_WEIGHTS_11) == inn[10].digitToInt() &&
                innCheckDigit(inn, INN_WEIGHTS_12) == inn[11].digitToInt()
            else -> false
        }
    }

    /** ИНН юрлица из 9 первых цифр (код налогового органа + номер записи). */
    fun completeCompany(first9: String): String {
        require(first9.length == 9 && first9.all(Char::isDigit))
        return first9 + innCheckDigit(first9, INN_WEIGHTS_10)
    }

    /** ИНН физлица/ИП из 10 первых цифр. */
    fun completeEntrepreneur(first10: String): String {
        require(first10.length == 10 && first10.all(Char::isDigit))
        val n11 = first10 + innCheckDigit(first10, INN_WEIGHTS_11)
        return n11 + innCheckDigit(n11, INN_WEIGHTS_12)
    }

    private fun innCheckDigit(digits: String, weights: IntArray): Int =
        weights.indices.sumOf { digits[it].digitToInt() * weights[it] } % 11 % 10
}
