package ru.smartcredit.api.feed

internal object FeedSegments {
    val SMB_TITLES = mapOf("MICRO" to "Микропредприятие", "SMALL" to "Малое предприятие", "MEDIUM" to "Среднее предприятие")
    val STAGE_TITLES = mapOf(
        "NONE" to "заявок пока нет", "DRAFT" to "есть черновик", "IN_REVIEW" to "заявка на рассмотрении",
        "INFO_REQUESTED" to "банку нужны данные", "DECISION" to "решение готово", "SIGNING" to "подписание договора",
        "ISSUED" to "кредит выдан", "REJECTED" to "отказ",
    )
}
