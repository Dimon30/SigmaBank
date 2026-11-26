package ru.smartcredit.fns

/** КПП: шаблон XSD ФНС, включая ненулевой код региона и допустимые символы причины учёта. */
object TaxRegistrationCode {
    private val KPP = Regex("([0-9][1-9]|[1-9][0-9])[0-9]{2}[0-9A-F]{2}[0-9]{3}")

    fun isValid(code: String): Boolean = KPP.matches(code)
}
