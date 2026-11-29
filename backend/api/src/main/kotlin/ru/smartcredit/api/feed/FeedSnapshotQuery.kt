package ru.smartcredit.api.feed

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ClientApplicationVisibility
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.company.CompanyRepository

import ru.smartcredit.api.application.Application
internal data class FeedSnapshot(val context: FeedContext, val applications: List<Application>)
@Service
internal class FeedSnapshotQuery(private val companies: CompanyRepository, private val applications: ClientApplicationVisibility,
    private val contexts: FeedContextQuery) {
    fun read(user: CurrentUser): FeedSnapshot {
        val company = companies.findById(user.requireCompany())!!
        val apps = applications.listVisible(user)
        val ctx = contexts.read(company, apps)
        return FeedSnapshot(ctx, apps)
    }
}
