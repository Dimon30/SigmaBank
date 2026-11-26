package ru.smartcredit.api.feed

import org.springframework.stereotype.Service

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
