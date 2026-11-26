package ru.smartcredit.api.application

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.Product
import tools.jackson.databind.JsonNode
import java.math.BigDecimal

/** Полнота и продуктовые ограничения заявки на переданном снимке данных, без запросов к БД. */
@Component
class ApplicationSubmissionPolicy {
    /** Проверка полноты перед отправкой: список полей с понятными сообщениями. */
    fun validate(app: Application, product: Product?, form: JsonNode): List<FieldProblem> {
        val problems = mutableListOf<FieldProblem>()
        if (product == null) {
            problems += FieldProblem("productCode", "Выберите кредитный продукт")
        } else {
            checkTerms(product, app, problems)
        }
        checkFinance(form, problems)
        checkSecurity(product, form, problems)
        if (app.bkiConsentAt == null) {
            problems += FieldProblem("bkiConsent", "Нужно согласие на запрос в бюро кредитных историй")
        }
        if (!form.at("/confirmations/dataAccurate").asBoolean(false)) {
            problems += FieldProblem("form.confirmations.dataAccurate", "Подтвердите достоверность сведений")
        }
        return problems
    }

    private fun checkFinance(form: JsonNode, problems: MutableList<FieldProblem>) {
        val revenue = form.at("/finance/annualRevenue")
        if (!revenue.isNumber || revenue.decimalValue() <= BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.annualRevenue", "Укажите выручку за последний год")
        }
        val payments = form.at("/finance/monthlyLoanPayments")
        if (!payments.isNumber || payments.decimalValue() < BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.monthlyLoanPayments", "Укажите платежи по текущим кредитам (0, если их нет)")
        }
    }

    private fun checkSecurity(product: Product?, form: JsonNode, problems: MutableList<FieldProblem>) {
        if (product?.collateral == Collateral.REQUIRED) {
            if (form.at("/collateral/type").asString("").isBlank()) {
                problems += FieldProblem("form.collateral.type", "Выберите, что будет в залоге")
            }
            val value = form.at("/collateral/value")
            if (!value.isNumber || value.decimalValue() <= BigDecimal.ZERO) {
                problems += FieldProblem("form.collateral.value", "Укажите примерную стоимость залога")
            }
        }
        if (product?.guaranteeRequired == true && !form.at("/guarantee/ownerGuarantee").asBoolean(false)) {
            problems += FieldProblem("form.guarantee.ownerGuarantee", "Для этого продукта нужно поручительство собственника")
        }
    }

    private fun checkTerms(product: Product, app: Application, problems: MutableList<FieldProblem>) {
        val amount = app.amount
        if (amount == null) {
            problems += FieldProblem("amount", "Укажите сумму кредита")
        } else if (amount < product.minAmount || amount > product.maxAmount) {
            problems += FieldProblem("amount", "Сумма по продукту «${product.name}» — от ${MoneyFormat.rub(product.minAmount)} до ${MoneyFormat.rub(product.maxAmount)}")
        }
        val term = app.termMonths
        if (term == null) {
            problems += FieldProblem("termMonths", "Укажите срок кредита")
        } else if (term < product.minTermMonths || term > product.maxTermMonths) {
            problems += FieldProblem("termMonths", "Срок по продукту — от ${product.minTermMonths} до ${product.maxTermMonths} мес.")
        }
        val purpose = app.purpose
        if (purpose == null) {
            problems += FieldProblem("purpose", "Укажите, на что нужны деньги")
        } else if (purpose !in product.purposes) {
            problems += FieldProblem("purpose", "Продукт «${product.name}» не подходит для цели «${purpose.title}»")
        }
    }
}
