package ru.smartcredit.api.common

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Единое представление денежных сумм в сообщениях клиенту и сотруднику. */
object MoneyFormat {
    fun rub(amount: BigDecimal): String =
        String.format(Locale.US, "%,d ₽", amount.setScale(0, RoundingMode.HALF_UP).toLong()).replace(',', ' ')
}
