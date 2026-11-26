package ru.smartcredit.api.product

/** Публичные сведения продукта: один формат для каталога и рекомендаций. */
internal object ProductViews {
    fun view(p: Product) = ProductView(
        code = p.code,
        name = p.name,
        tagline = p.tagline,
        description = p.description,
        purposes = p.purposes.map { PurposeView(it, it.title, it.hint) },
        minAmount = p.minAmount,
        maxAmount = p.maxAmount,
        minTermMonths = p.minTermMonths,
        maxTermMonths = p.maxTermMonths,
        rateFrom = p.baseRate,
        collateral = p.collateral,
        collateralTitle = p.collateral.title,
        guaranteeRequired = p.guaranteeRequired,
        minBusinessAgeMonths = p.minBusinessAgeMonths,
        repayment = p.repayment,
        repaymentTitle = p.repayment.title,
        requiredDocuments = p.requiredDocuments,
        advantages = p.advantages,
        termOptions = CreditInputPolicy.terms(p.minTermMonths, p.maxTermMonths),
    )

}
