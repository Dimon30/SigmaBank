package ru.smartcredit.api.feed

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ClientTimeline
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.Company
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.util.UUID

enum class FeedKind { NEXT_STEP, OFFER, EVENT, NEWS, TIP }

/** Карточка ленты. why — почему клиент её видит (прозрачность персонализации). */
data class FeedCard(
    val key: String,
    val kind: FeedKind,
    val title: String,
    val body: String,
    val link: String?,
    val linkTitle: String?,
    val at: OffsetDateTime,
    val pinned: Boolean,
    val read: Boolean,
    val why: List<String>,
)

/**
 * Открытые сведения ФНС и обороты по счёту для персонализации, пока у клиента нет заявок.
 * Кэш на 10 минут — лента не нагружает источники.
 */
@Component
class CompanyInsights(private val sources: SourceClients) {
    private data class Entry(val taxpayer: TaxpayerData?, val turnover: TurnoverData?, val at: Instant)

    private val cache = ConcurrentHashMap<String, Entry>()

    fun of(inn: String): Pair<TaxpayerData?, TurnoverData?> {
        val entry = cache[inn]?.takeIf { Duration.between(it.at, Instant.now()) < Duration.ofMinutes(10) }
            ?: Entry(
                (sources.taxpayer(inn) as? SourceResult.Ok)?.data,
                (sources.turnover(inn) as? SourceResult.Ok)?.data,
                Instant.now(),
            ).also { cache[inn] = it }
        return entry.taxpayer to entry.turnover
    }
}

/** Для кого подобрана лента — показываем клиенту. */
data class FeedProfile(val segments: List<String>)

data class FeedResponse(val profile: FeedProfile, val cards: List<FeedCard>)

private data class ContentItem(
    val id: UUID, val kind: FeedKind, val title: String, val body: String, val link: String?, val linkTitle: String?,
    val targeting: Map<String, Any?>, val priority: Int, val publishedAt: OffsetDateTime,
)

/** Шаги конвейера, которые не попадают в ленту. */
private val PIPELINE_STEPS = setOf(ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING)

/**
 * Персональная лента (требование демонстрации, стр. 7 кейса): меняется под клиента — по сегменту,
 * отрасли, категории МСП, отношениям с банком и стадии его заявок. Правила ранжирования прозрачные.
 */
@Service
class FeedService(
    private val jdbc: JdbcClient,
    private val json: Jsonb,
    private val companies: CompanyRepository,
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val assessments: AssessmentRepository,
    private val insights: CompanyInsights,
) {
    fun feed(user: CurrentUser): FeedResponse {
        val company = companies.findById(user.requireCompany())!!
        val apps = applications.listByCompany(company.id)
        val read = jdbc.sql("select item_key from feed_reads where user_id = :user").param("user", user.id)
            .query(String::class.java).list().toSet()
        val ctx = context(company, apps)

        val cards = buildList {
            addAll(nextSteps(apps))
            addAll(offers(ctx, apps))
            addAll(recentEvents(apps))
            addAll(content(ctx))
        }.map { it.copy(read = it.key in read) }
            .sortedWith(compareByDescending<FeedCard> { it.pinned }.thenByDescending { it.at })

        return FeedResponse(FeedProfile(ctx.labels), cards)
    }

    fun markRead(user: CurrentUser, key: String) {
        jdbc.sql("insert into feed_reads (user_id, item_key) values (:user, :key) on conflict do nothing")
            .param("user", user.id).param("key", key.take(100)).update()
    }

    // ---------------------------------------------------------------- контекст клиента

    private data class Context(
        val kind: EntityKind,
        val section: Char?,
        val smb: String?,
        val bankClient: Boolean?,
        val turnover: BigDecimal?,
        val stages: Set<String>,
        val labels: List<String>,
        val okved: String?,
    )

    private fun context(company: Company, apps: List<Application>): Context {
        val latest = apps.firstOrNull { it.status != ApplicationStatus.DRAFT }
        val sources = latest?.let { assessments.sources(it.id).associateBy { s -> s.source } }.orEmpty()
        val fromApps = sources[SourceCode.PB]?.takeIf { it.status == "OK" }?.payload?.let { json.read(it, TaxpayerData::class.java) } to
            sources[SourceCode.ABS]?.takeIf { it.status == "OK" }?.payload?.let { json.read(it, TurnoverData::class.java) }
        val (taxpayer, turnover) = if (fromApps.first != null || fromApps.second != null) fromApps else insights.of(company.inn)
        val section = company.okvedMain?.let(Okved::sectionOf)
        val stages = if (apps.isEmpty()) setOf("NONE") else apps.map { stageOf(it.status) }.toSet()
        val labels = buildList {
            add(if (company.kind == EntityKind.IP) "ИП" else "Юрлицо")
            section?.let { s -> add(Okved.SECTIONS[s]?.let { "Отрасль: ${it.lowercase()}" } ?: "Раздел ОКВЭД $s") }
            taxpayer?.smbCategory?.let { add(SMB_TITLES[it] ?: it) }
            if (turnover?.isClient == true) add("Клиент банка")
        }
        return Context(company.kind, section, taxpayer?.smbCategory, turnover?.isClient, turnover?.averageMonthlyCredit,
            stages, labels, company.okvedMain)
    }

    private fun stageOf(status: ApplicationStatus): String = when (status) {
        ApplicationStatus.DRAFT -> "DRAFT"
        ApplicationStatus.SUBMITTED, ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING,
        ApplicationStatus.MANUAL_REVIEW -> "IN_REVIEW"
        ApplicationStatus.INFO_REQUESTED -> "INFO_REQUESTED"
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER -> "DECISION"
        ApplicationStatus.OFFER_ACCEPTED, ApplicationStatus.SIGNED -> "SIGNING"
        ApplicationStatus.ISSUED -> "ISSUED"
        ApplicationStatus.REJECTED -> "REJECTED"
        ApplicationStatus.DECLINED, ApplicationStatus.CANCELLED -> "CLOSED"
    }

    // ---------------------------------------------------------------- следующий шаг (закреплённые)

    private fun nextSteps(apps: List<Application>): List<FeedCard> = apps.mapNotNull { a ->
        val (title, body) = when (a.status) {
            ApplicationStatus.INFO_REQUESTED -> "Банк ждёт ваш ответ по заявке ${a.number}" to "Ответьте на вопрос — заявка продолжит рассмотрение автоматически."
            ApplicationStatus.APPROVED -> "Кредит одобрен — заявка ${a.number}" to "Посмотрите условия и примите предложение."
            ApplicationStatus.COUNTER_OFFER -> "Банк предлагает другие условия — заявка ${a.number}" to "Сравните условия с запросом и примите решение."
            ApplicationStatus.OFFER_ACCEPTED -> "Подпишите договор по заявке ${a.number}" to "Подписание — паролем от кабинета, без SMS и визита в банк."
            ApplicationStatus.DRAFT -> "Черновик ${a.number} ждёт отправки" to "Данные сохранены — осталось заполнить заявку и отправить её."
            else -> return@mapNotNull null
        }
        FeedCard("step:${a.id}:${a.status}", FeedKind.NEXT_STEP, title, body, "/applications/${a.id}", "Открыть заявку",
            a.updatedAt, pinned = true, read = false, why = listOf("Нужно ваше действие по заявке"))
    }

    // ---------------------------------------------------------------- персональные предложения

    private fun offers(ctx: Context, apps: List<Application>): List<FeedCard> = buildList {
        val turnover = ctx.turnover
        if (ctx.bankClient == true && turnover != null) {
            val limit = turnover.multiply(BigDecimal("0.5")).min(BigDecimal(5_000_000))
                .divide(BigDecimal(50_000), 0, RoundingMode.DOWN).multiply(BigDecimal(50_000))
            if (limit >= BigDecimal(100_000)) {
                add(FeedCard("offer:overdraft", FeedKind.OFFER, "Предварительно одобрен овердрафт до ${CreditPolicy.rub(limit)}",
                    "Лимит на расчётном счёте на случай, если покупатели задерживают оплату. Проценты — только за использованные деньги.",
                    "/credit", "Подобрать кредит", OffsetDateTime.now().minusHours(6), pinned = false, read = false,
                    why = listOf("Вы клиент банка: средние поступления на счёт — ${CreditPolicy.rub(turnover)} в месяц")))
            }
        }
        apps.firstOrNull { it.status == ApplicationStatus.COUNTER_OFFER }?.let { a ->
            add(FeedCard("offer:collateral:${a.id}", FeedKind.OFFER, "Нужна полная сумма? Рассмотрите кредит с залогом",
                "С залогом нагрузка оценивается мягче, а ставка ниже. Подберите продукт под ту же задачу.",
                "/credit", "Подобрать продукт", a.updatedAt.minusMinutes(1), pinned = false, read = false,
                why = listOf("По вашей заявке ${a.number} банк предложил меньшую сумму")))
        }
    }

    // ---------------------------------------------------------------- новости по заявкам

    /** В ленту попадают вехи заявки; промежуточные шаги конвейера остаются в истории заявки. */
    private fun ApplicationEvent.isMilestone(): Boolean = when (type) {
        EventTypes.DRAFT_CREATED, EventTypes.SOURCES_COLLECTED, EventTypes.SOURCE_RETRY, EventTypes.SCORING_COMPLETED,
        EventTypes.DOCUMENT_UPLOADED, EventTypes.DOCUMENT_REMOVED -> false
        EventTypes.STATUS_CHANGED -> toStatus !in PIPELINE_STEPS
        else -> true
    }

    private fun recentEvents(apps: List<Application>): List<FeedCard> {
        val numbers = apps.associate { it.id to it.number }
        return apps.flatMap { events.listByApplication(it.id) }
            .filter { it.isMilestone() }
            .mapNotNull { e -> ClientTimeline.clientTimelineItem(e)?.let { e to it } }
            .sortedByDescending { it.first.id }
            .take(5)
            .map { (e, item) ->
                FeedCard("event:${e.id}", FeedKind.EVENT, item.title, listOfNotNull("Заявка ${numbers[e.applicationId]}", item.description).joinToString(" · "),
                    "/applications/${e.applicationId}", "Открыть заявку", e.createdAt, pinned = false, read = false,
                    why = listOf("Событие по вашей заявке"))
            }
    }

    // ---------------------------------------------------------------- материалы с таргетингом

    private fun content(ctx: Context): List<FeedCard> {
        val items = jdbc.sql("select * from content_items order by published_at desc").query { rs, _ ->
            ContentItem(
                rs.getObject("id", UUID::class.java), FeedKind.valueOf(rs.getString("kind")), rs.getString("title"),
                rs.getString("body"), rs.getString("link"), rs.getString("link_title"),
                json.mapper.readValue(rs.getString("targeting"), Map::class.java) as Map<String, Any?>,
                rs.getInt("priority"), rs.getObject("published_at", OffsetDateTime::class.java),
            )
        }.list()

        return items.mapNotNull { item -> match(item, ctx)?.let { item to it } }
            .sortedByDescending { (item, why) -> item.priority + why.size * 20 }
            .take(8)
            .map { (item, why) ->
                FeedCard("content:${item.id}", item.kind, item.title, item.body, item.link, item.linkTitle, item.publishedAt,
                    pinned = false, read = false, why = why.ifEmpty { listOf("Полезно всем клиентам") })
            }
    }

    /** null — материал не подходит клиенту; иначе — человекочитаемые причины, почему подходит. */
    @Suppress("UNCHECKED_CAST")
    private fun match(item: ContentItem, ctx: Context): List<String>? {
        val t = item.targeting
        val why = mutableListOf<String>()
        (t["kinds"] as? List<String>)?.let {
            if (ctx.kind.name !in it) return null
            why += if (ctx.kind == EntityKind.IP) "Для индивидуальных предпринимателей" else "Для юрлиц"
        }
        (t["sections"] as? List<String>)?.let {
            val section = ctx.section?.toString() ?: return null
            if (section !in it) return null
            why += "Для вашей отрасли: ${Okved.SECTIONS[ctx.section]?.lowercase()} (ОКВЭД ${ctx.okved})"
        }
        (t["stages"] as? List<String>)?.let {
            val hit = ctx.stages.firstOrNull { s -> s in it } ?: return null
            why += "По статусу вашей заявки: ${STAGE_TITLES[hit] ?: hit}"
        }
        (t["smb"] as? List<String>)?.let {
            if (ctx.smb == null || ctx.smb !in it) return null
            why += "Для категории: ${SMB_TITLES[ctx.smb]?.lowercase()}"
        }
        (t["bankClient"] as? Boolean)?.let {
            if (ctx.bankClient != it) return null
            why += "Вы клиент банка"
        }
        return why
    }

    companion object {
        private val SMB_TITLES = mapOf("MICRO" to "Микропредприятие", "SMALL" to "Малое предприятие", "MEDIUM" to "Среднее предприятие")
        private val STAGE_TITLES = mapOf(
            "NONE" to "заявок пока нет", "DRAFT" to "есть черновик", "IN_REVIEW" to "заявка на рассмотрении",
            "INFO_REQUESTED" to "банку нужны данные", "DECISION" to "решение готово", "SIGNING" to "подписание договора",
            "ISSUED" to "кредит выдан", "REJECTED" to "отказ",
        )
    }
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
