package ru.smartcredit.fns

/** ОГРН и ОГРНИП: проверка и дополнение номера одной формулой контрольной цифры. */
object RegistrationNumber {
    fun isValid(number: String): Boolean {
        if (!number.all(Char::isDigit)) return false
        return when (number.length) {
            13, 15 -> checkDigit(number.dropLast(1)) == number.last().digitToInt()
            else -> false
        }
    }

    /** Контрольная цифра по первым 12 или 14 цифрам номера. */
    fun complete(body: String): String = body + checkDigit(body)

    private fun checkDigit(body: String): Int = when (body.length) {
        12 -> (body.toLong() % 11 % 10).toInt()
        14 -> (body.toLong() % 13 % 10).toInt()
        else -> throw IllegalArgumentException("ОГРН: ожидается 12 или 14 цифр без контрольной")
    }
}
