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

/** Собирает ленту, сохраняя закрепление, порядок дат и пользовательские отметки прочтения. */
@Service
class FeedService internal constructor(
    private val snapshots: FeedSnapshotQuery,
    private val cards: FeedCardsComposer,
    private val reads: FeedReadRepository,
) {
    fun feed(user: CurrentUser): FeedResponse {
        val snapshot = snapshots.read(user)
        return cards.compose(snapshot, reads.keys(user.id))

    }

    fun markRead(user: CurrentUser, key: String) = reads.mark(user.id, key)
}

@RestController
@RequestMapping("/api/v1/client/feed")
@Tag(name = "client-feed", description = "Персональная лента: следующие шаги, предложения, новости и советы под клиента")
class FeedController(private val feed: FeedService) {

    @GetMapping
    @Operation(summary = "Лента клиента (у каждой карточки — почему она показана)")
    fun get(@AuthenticationPrincipal jwt: Jwt) = feed.feed(CurrentUser.from(jwt))

    @PostMapping("/{key}/read")
    @Operation(summary = "Отметить карточку прочитанной")
    fun read(@AuthenticationPrincipal jwt: Jwt, @PathVariable key: String) = feed.markRead(CurrentUser.from(jwt), key)
}
