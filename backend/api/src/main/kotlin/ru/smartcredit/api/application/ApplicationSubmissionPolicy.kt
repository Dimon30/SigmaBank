package ru.smartcredit.api.application

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.Collateral
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.Purpose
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
        if (app.purpose == Purpose.OTHER && app.purposeDescription.isNullOrBlank()) {
            problems += FieldProblem("purposeDescription", "Опишите, на что нужны деньги")
        }
        if ((app.purposeDescription?.length ?: 0) > 2000) problems += FieldProblem("purposeDescription", "Описание — не длиннее 2000 символов")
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
        if (!validMoney(revenue) || revenue.decimalValue() <= BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.annualRevenue", "Укажите выручку за последний год")
        }
        val payments = form.at("/finance/monthlyLoanPayments")
        if (!validMoney(payments) || payments.decimalValue() < BigDecimal.ZERO) {
            problems += FieldProblem("form.finance.monthlyLoanPayments", "Укажите платежи по текущим кредитам (0, если их нет)")
        }
        val profit = form.at("/finance/netProfit")
        if (!profit.isMissingNode && !profit.isNull && !validMoney(profit)) problems += FieldProblem("form.finance.netProfit", "Укажите прибыль или убыток числом")
        val employees = form.at("/finance/employees")
        if (!employees.isMissingNode && !employees.isNull && (!employees.isIntegralNumber || !employees.canConvertToInt() || employees.intValue() < 0)) {
            problems += FieldProblem("form.finance.employees", "Число сотрудников — целое неотрицательное число")
        }
    }

    private fun checkSecurity(product: Product?, form: JsonNode, problems: MutableList<FieldProblem>) {
        val collateral = form.at("/collateral")
        val hasCollateral = !collateral.at("/type").isNull && !collateral.at("/type").isMissingNode ||
            !collateral.at("/value").isNull && !collateral.at("/value").isMissingNode || collateral.at("/description").asString("").isNotBlank()
        if (product?.collateral == Collateral.REQUIRED || (product?.collateral == Collateral.OPTIONAL && hasCollateral)) {
            if (form.at("/collateral/type").asString("") !in setOf("EQUIPMENT", "VEHICLE", "REAL_ESTATE")) {
                problems += FieldProblem("form.collateral.type", "Выберите, что будет в залоге")
            }
            val value = form.at("/collateral/value")
            if (!validMoney(value) || value.decimalValue() <= BigDecimal.ZERO) {
                problems += FieldProblem("form.collateral.value", "Укажите примерную стоимость залога")
            }
        }
        if (product?.collateral != Collateral.NONE && collateral.at("/description").asString("").length > 2000) {
            problems += FieldProblem("form.collateral.description", "Описание залога — не длиннее 2000 символов")
        }
        if (product?.guaranteeRequired == true && !form.at("/guarantee/ownerGuarantee").asBoolean(false)) {
            problems += FieldProblem("form.guarantee.ownerGuarantee", "Для этого продукта нужно поручительство собственника")
        }
    }

    private fun validMoney(value: JsonNode): Boolean = value.isNumber && value.decimalValue().abs() <= MAX_MONEY

    companion object { private val MAX_MONEY = BigDecimal("9007199254740991") }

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
