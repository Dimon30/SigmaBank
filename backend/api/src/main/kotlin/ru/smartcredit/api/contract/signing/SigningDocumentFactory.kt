package ru.smartcredit.api.contract.signing

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.product.ProductRepository
import java.security.MessageDigest
import java.time.LocalDate

@Component
internal class SigningDocumentFactory(private val contracts: ContractRepository, private val products: ProductRepository) {
    fun create(app: Application, terms: SigningTerms): UnsignedContractDocument {
        val number = contracts.nextNumber()
        val product = app.productId?.let(products::findById)?.name ?: "Кредит"
        val offer = terms.offer
        val document = """
            КРЕДИТНЫЙ ДОГОВОР № $number (демонстрационный)
            Заёмщик: ${terms.borrower}, ИНН ${terms.inn}
            Продукт: $product
            Сумма: ${MoneyFormat.rub(offer.amount)}; срок: ${offer.termMonths} мес.; ставка: ${offer.rate.stripTrailingZeros().toPlainString()}% годовых
            Ежемесячный платёж: ${MoneyFormat.rub(offer.monthlyPayment)}; погашение — равными платежами
            Заявка: ${app.number}; дата: ${LocalDate.now()}
            Подписание — простой электронной подписью в кредитном кабинете (Федеральный закон № 63-ФЗ, ст. 9)
        """.trimIndent()
        val hash = MessageDigest.getInstance("SHA-256").digest(document.toByteArray()).joinToString("") { "%02x".format(it) }
        return UnsignedContractDocument(number, hash, "Кредитный договор $number")
    }
}
