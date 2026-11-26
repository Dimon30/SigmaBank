package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component

@Component
class ApplicationCreditQuery(private val review: ApplicationReviewQuery, private val offers: ApplicationOfferQuery,
    private val contracts: ApplicationContractQuery) {
    fun read(subject: ApplicationCreditSubject): ApplicationCredit = ApplicationCredit(
        review.read(subject.application), offers.offer(subject.application, subject.product), contracts.view(subject.application.id),
    )
}
