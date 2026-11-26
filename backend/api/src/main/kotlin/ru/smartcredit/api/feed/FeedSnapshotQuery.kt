package ru.smartcredit.api.feed

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.company.CompanyRepository

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.company.Company
internal data class FeedSnapshot(val context: FeedContext, val applications: List<Application>)
@Service
internal class FeedSnapshotQuery(private val companies: CompanyRepository, private val applications: ApplicationRepository,
    private val contexts: FeedContextQuery) {
    fun read(user: CurrentUser): FeedSnapshot {
        val company = companies.findById(user.requireCompany())!!
        val apps = applications.listByCompany(company.id)
        val ctx = contexts.read(company, apps)
        return FeedSnapshot(ctx, apps)
    }
}
