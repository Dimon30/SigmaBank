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
@Service
internal class FeedCardsComposer(private val events: ApplicationFeedEvents, private val content: FeedContentQuery) {
    fun compose(snapshot: FeedSnapshot, read: Set<String>): FeedResponse {
        val ctx = snapshot.context
        val apps = snapshot.applications
        val cards = buildList {
            addAll(ApplicationNextSteps.nextSteps(apps))
            addAll(ApplicationOffers.offers(ctx, apps))
            addAll(events.recentEvents(apps))
            addAll(content.cards(ctx))
        }
        return FeedCardOrder.response(ctx.labels, cards, read)
    }
}

internal object FeedCardOrder {
    fun response(labels: List<String>, cards: List<FeedCard>, read: Set<String>): FeedResponse {
        val ordered = cards.map { it.copy(read = it.key in read) }
            .sortedWith(compareByDescending<FeedCard> { it.pinned }.thenByDescending { it.at })
        return FeedResponse(FeedProfile(labels), ordered)
    }
}
