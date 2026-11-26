package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application

@Service
class ApplicationReviewQuery(private val decisions: ApplicationDecisionQuery, private val information: ApplicationInformationQuery) {
    fun read(app: Application): ApplicationReview = ApplicationReview(decisions.read(app), information.read(app))
}
