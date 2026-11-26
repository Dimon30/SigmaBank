package ru.smartcredit.mocks.accounting

import ru.smartcredit.fns.PersonName

internal object AccountingSigner {
    fun initials(head: PersonName?): String = head?.let {
        "${it.lastName} ${it.firstName.first()}." + (it.middleName?.let { m -> " ${m.first()}." } ?: "")
    } ?: ""

}
