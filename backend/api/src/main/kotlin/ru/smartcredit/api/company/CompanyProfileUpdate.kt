package ru.smartcredit.api.company

import org.springframework.http.HttpStatus
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.FieldProblem
import java.net.URI

data class CompanyProfileUpdate(
    val brand: String = "",
    val contactPhone: String = "",
    val contactEmail: String = "",
    val website: String = "",
    val actualAddress: String = "",
    val description: String = "",
) {
    fun validated(): CompanyProfileUpdate {
        val value = copy(brand = brand.trim(), contactPhone = contactPhone.trim(), contactEmail = contactEmail.trim().lowercase(),
            website = website.trim(), actualAddress = actualAddress.trim(), description = description.trim())
        val problems = buildList {
            if (value.brand.length > 200) add(FieldProblem("brand", "Не длиннее 200 символов"))
            if (value.contactPhone.isNotEmpty() && (!PHONE.matches(value.contactPhone) || value.contactPhone.count(Char::isDigit) !in 10..15)) {
                add(FieldProblem("contactPhone", "Укажите телефон с кодом города или оператора"))
            }
            if (value.contactEmail.isNotEmpty() && (!EMAIL.matches(value.contactEmail) || value.contactEmail.length > 254)) {
                add(FieldProblem("contactEmail", "Проверьте email компании"))
            }
            if (value.website.isNotEmpty() && (value.website.length > 500 || !validWebsite(value.website))) {
                add(FieldProblem("website", "Укажите адрес сайта, начиная с https:// или http://"))
            }
            if (value.actualAddress.length > 500) add(FieldProblem("actualAddress", "Не длиннее 500 символов"))
            if (value.description.length > 2000) add(FieldProblem("description", "Не длиннее 2000 символов"))
        }
        if (problems.isNotEmpty()) throw ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте данные компании", problems)
        return value
    }

    private fun validWebsite(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    companion object {
        private val PHONE = Regex("^\\+?[0-9 ()-]{10,30}$")
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}
