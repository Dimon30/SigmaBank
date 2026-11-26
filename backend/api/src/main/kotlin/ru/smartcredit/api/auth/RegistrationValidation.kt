package ru.smartcredit.api.auth

import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.fns.Requisites

/** Проверка введённых данных без реестра, БД и создания пользователя. */
internal object RegistrationValidation {
    fun validate(r: RegistrationRequest): List<FieldProblem> = buildList {
        checkIdentity(r, this)
        checkContacts(r, this)
        checkCredentials(r, this)
        if (!r.personalDataConsent) add(FieldProblem("personalDataConsent", "Без согласия на обработку персональных данных подключить кабинет нельзя"))
        if (!r.authorityConfirmed) add(FieldProblem("authorityConfirmed", "Подтвердите, что представляете компанию"))
    }

    private fun checkIdentity(r: RegistrationRequest, problems: MutableList<FieldProblem>) = with(problems) {
        innProblem(r.inn.filter(Char::isDigit))?.let { add(FieldProblem("inn", it)) }
        nameProblem(r.lastName, "фамилию")?.let { add(FieldProblem("lastName", it)) }
        nameProblem(r.firstName, "имя")?.let { add(FieldProblem("firstName", it)) }
        r.middleName?.takeIf { it.isNotBlank() }?.let { m -> nameProblem(m, "отчество")?.let { add(FieldProblem("middleName", it)) } }
        if (r.position.isBlank()) add(FieldProblem("position", "Укажите должность"))
        else if (r.position.trim().length > 100) add(FieldProblem("position", "Не длиннее 100 символов"))
    }

    private fun checkContacts(r: RegistrationRequest, problems: MutableList<FieldProblem>) = with(problems) {
        if (phone(r.phone) == null) add(FieldProblem("phone", "Мобильный номер: +7 9XX XXX-XX-XX"))
        if (!EMAIL.matches(r.email.trim()) || r.email.length > 254) add(FieldProblem("email", "Проверьте email"))
    }

    private fun checkCredentials(r: RegistrationRequest, problems: MutableList<FieldProblem>) = with(problems) {
        if (!LOGIN.matches(r.login.trim().lowercase())) {
            add(FieldProblem("login", "3–32 символа: латинские буквы, цифры, точка, дефис или подчёркивание"))
        }
        val p = r.password
        when {
            p.length < 8 -> add(FieldProblem("password", "Не короче 8 символов"))
            p.length > 72 -> add(FieldProblem("password", "Не длиннее 72 символов"))
            !p.any(Char::isLetter) || !p.any(Char::isDigit) -> add(FieldProblem("password", "Нужны и буквы, и цифры"))
            p.equals(r.login.trim(), ignoreCase = true) -> add(FieldProblem("password", "Пароль не должен совпадать с логином"))
        }
    }

    fun innProblem(inn: String): String? = when {
        inn.length != 10 && inn.length != 12 -> "ИНН — 10 цифр у организации или 12 у ИП"
        !Requisites.isValidInn(inn) -> "Проверьте ИНН: не сходятся контрольные цифры"
        else -> null
    }

    private fun nameProblem(value: String, what: String): String? {
        val v = value.trim()
        return when {
            v.isEmpty() -> "Укажите $what"
            !NAME.matches(v) -> "Только буквы, дефис и пробел"
            else -> null
        }
    }

    private val NAME = Regex("^[А-ЯЁа-яёA-Za-z][А-ЯЁа-яёA-Za-z' -]{0,49}$")
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    private val LOGIN = Regex("^[a-z0-9][a-z0-9._-]{2,31}$")

    /** Российский мобильный номер в виде +79XXXXXXXXX; 8 и 7 в начале, скобки, пробелы и дефисы допускаются. */
    fun phone(raw: String): String? {
        var digits = raw.filter(Char::isDigit)
        if (digits.length == 11 && digits.startsWith("8")) digits = "7" + digits.drop(1)
        if (digits.length == 10 && digits.startsWith("9")) digits = "7$digits"
        return if (digits.length == 11 && digits.startsWith("79")) "+$digits" else null
    }
}
