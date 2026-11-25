package ru.smartcredit.api.backoffice

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.document.DocumentService
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.Factor
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.company.CompanyView
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ScheduleRow
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

/** Группы очереди: что требует решения специалиста, что идёт по конвейеру, что ждёт клиента, что закрыто. */
enum class QueueGroup(val title: String, val statuses: Set<ApplicationStatus>) {
    REVIEW("Ждут решения специалиста", setOf(ApplicationStatus.MANUAL_REVIEW)),
    PIPELINE("Обрабатывает конвейер", setOf(ApplicationStatus.SUBMITTED, ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT, ApplicationStatus.SCORING)),
    CLIENT("Ждут клиента", setOf(ApplicationStatus.INFO_REQUESTED, ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.OFFER_ACCEPTED, ApplicationStatus.SIGNED)),
    CLOSED("Завершены", setOf(ApplicationStatus.ISSUED, ApplicationStatus.REJECTED, ApplicationStatus.DECLINED, ApplicationStatus.CANCELLED)),
}

data class QueueItem(
    val id: UUID,
    val number: String,
    val companyName: String,
    val inn: String,
    val productName: String?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val status: ApplicationStatus,
    val statusTitle: String,
    val group: QueueGroup,
    val score: Int?,
    val grade: String?,
    val recommendation: Outcome?,
    val flags: List<String>,
    val assignee: String?,
    val submittedAt: OffsetDateTime?,
    val updatedAt: OffsetDateTime,
    val slaDueAt: OffsetDateTime?,
    val slaOverdue: Boolean,
)

data class QueueResponse(val items: List<QueueItem>, val counts: Map<QueueGroup, Int>)

data class SourceView(
    val source: SourceCode,
    val title: String,
    val status: String,
    val statusTitle: String,
    val latencyMs: Int?,
    val error: String?,
    val receivedAt: OffsetDateTime,
)

data class ScoringView(
    val score: Int,
    val grade: String,
    val pd: BigDecimal,
    val qualityCategory: String,
    val modelVersion: String,
    val factors: List<Factor>,
    val createdAt: OffsetDateTime,
)

data class DecisionBankView(
    val id: Long,
    val outcome: Outcome,
    val decidedBy: String,
    val employeeName: String?,
    val policyVersion: String,
    val recommendation: Outcome?,
    val reasons: List<Reason>,
    val clientMessage: String,
    val metrics: JsonNode,
    val comment: String?,
    val createdAt: OffsetDateTime,
)

data class BankTimelineItem(val id: Long, val type: String, val title: String, val description: String?, val at: OffsetDateTime, val actor: String)

data class DossierApplication(
    val id: UUID,
    val number: String,
    val status: ApplicationStatus,
    val statusTitle: String,
    val productCode: String?,
    val productName: String?,
    val productBaseRate: BigDecimal?,
    val productMinAmount: BigDecimal?,
    val productMaxAmount: BigDecimal?,
    val productMinTerm: Int?,
    val productMaxTerm: Int?,
    val autoDecisionLimit: BigDecimal?,
    val amount: BigDecimal?,
    val termMonths: Int?,
    val purposeTitle: String?,
    val purposeDescription: String?,
    val form: JsonNode,
    val bkiConsentAt: OffsetDateTime?,
    val submittedAt: OffsetDateTime?,
    val assignee: String?,
    val assigneeId: UUID?,
    val version: Long,
)

data class DossierOffer(
    val productName: String,
    val amount: BigDecimal,
    val termMonths: Int,
    val rate: BigDecimal,
    val monthlyPayment: BigDecimal,
    val state: String,
    val expiresAt: OffsetDateTime,
)

data class DossierContract(
    val number: String,
    val signedAt: OffsetDateTime?,
    val signatureId: String?,
    val documentHash: String,
    val disbursedAt: OffsetDateTime?,
    val loanAccount: String?,
    val schedule: List<ScheduleRow>,
)

data class DossierActions(
    val canAssign: Boolean,
    val canDecide: Boolean,
    val canRequestInfo: Boolean,
    /** Лимит решения сотрудника (руководитель — без лимита). */
    val decisionLimit: BigDecimal?,
)

data class Dossier(
    val application: DossierApplication,
    val company: CompanyView,
    val taxpayer: TaxpayerData?,
    val statements: StatementsData?,
    val creditReport: BkiReportData?,
    val turnover: TurnoverData?,
    val sources: List<SourceView>,
    val scoring: ScoringView?,
    val decisions: List<DecisionBankView>,
    val recommendedOffer: OfferTerms?,
    val offer: DossierOffer?,
    val infoRequest: InfoRequestBankView?,
    val contract: DossierContract?,
    val documents: List<DocumentView>,
    val timeline: List<BankTimelineItem>,
    val actions: DossierActions,
)

data class InfoRequestBankView(
    val question: String,
    val requiredDocuments: List<String>,
    val requestedBy: String,
    val state: String,
    val answer: String?,
    val createdAt: OffsetDateTime,
    val answeredAt: OffsetDateTime?,
)

data class EmployeeDecisionRequest(
    val outcome: Outcome,
    val amount: BigDecimal? = null,
    val termMonths: Int? = null,
    val rate: BigDecimal? = null,
    /** Объяснение для клиента — обязательно, клиент видит его в кабинете. */
    val clientMessage: String,
    /** Внутренний комментарий для аудита. */
    val comment: String? = null,
)

data class EmployeeInfoRequest(val question: String, val requiredDocuments: List<String> = emptyList())

@Service
class BankService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val assessments: AssessmentRepository,
    private val companyService: CompanyService,
    private val products: ProductRepository,
    private val contracts: ContractRepository,
    private val users: UserRepository,
    private val jdbc: JdbcClient,
    private val json: Jsonb,
    private val documents: DocumentService,
    private val decisions: BankDecisionService,
) {
    // ---------------------------------------------------------------- очередь

    fun queue(group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser): QueueResponse {
        val rows = jdbc.sql(
            """
            select a.id, a.number, a.status, a.amount, a.term_months, a.submitted_at, a.updated_at, a.assignee_id,
                   coalesce(c.brand, c.short_name, c.full_name, c.inn) as company_name, c.inn,
                   p.name as product_name, u.full_name as assignee_name,
                   s.score, s.grade, d.recommendation, d.reasons,
                   (select max(e.created_at) from application_events e where e.application_id = a.id and e.to_status = a.status) as status_since
            from applications a
            join companies c on c.id = a.company_id
            left join products p on p.id = a.product_id
            left join users u on u.id = a.assignee_id
            left join lateral (select score, grade from scoring_results where application_id = a.id order by id desc limit 1) s on true
            left join lateral (select recommendation, reasons from decisions where application_id = a.id order by id desc limit 1) d on true
            where a.status <> 'DRAFT'
            order by a.updated_at desc
            limit 500
            """,
        ).query { rs, _ ->
            val status = ApplicationStatus.valueOf(rs.getString("status"))
            val since = rs.getObject("status_since", OffsetDateTime::class.java) ?: rs.getObject("updated_at", OffsetDateTime::class.java)
            val due = when (status) {
                ApplicationStatus.MANUAL_REVIEW -> since.plusHours(8)
                in QueueGroup.PIPELINE.statuses -> since.plusMinutes(15)
                else -> null
            }
            val reasons = json.readList(rs.getString("reasons"), Reason::class.java)
            QueueItem(
                id = rs.getObject("id", UUID::class.java),
                number = rs.getString("number"),
                companyName = rs.getString("company_name"),
                inn = rs.getString("inn"),
                productName = rs.getString("product_name"),
                amount = rs.getBigDecimal("amount"),
                termMonths = rs.getObject("term_months", Integer::class.java)?.toInt(),
                status = status,
                statusTitle = status.title,
                group = QueueGroup.entries.first { status in it.statuses },
                score = rs.getObject("score", Integer::class.java)?.toInt(),
                grade = rs.getString("grade"),
                recommendation = rs.getString("recommendation")?.let(Outcome::valueOf),
                flags = if (status == ApplicationStatus.MANUAL_REVIEW) reasons.mapNotNull { FLAG_TITLES[it.code] } else emptyList(),
                assignee = rs.getString("assignee_name"),
                submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java),
                updatedAt = rs.getObject("updated_at", OffsetDateTime::class.java),
                slaDueAt = due,
                slaOverdue = due != null && due.isBefore(OffsetDateTime.now()),
            ) to rs.getObject("assignee_id", UUID::class.java)
        }.list()

        val filtered = rows.filter { (item, assigneeId) ->
            (group == null || item.group == group) &&
                (!mine || assigneeId == user.id) &&
                (query.isNullOrBlank() || item.number.contains(query, true) || item.companyName.contains(query, true) || item.inn.contains(query))
        }.map { it.first }
            .sortedWith(compareByDescending<QueueItem> { it.status == ApplicationStatus.MANUAL_REVIEW }.thenByDescending { it.updatedAt })
        val counts = QueueGroup.entries.associateWith { g -> rows.count { it.first.group == g } }
        return QueueResponse(filtered, counts)
    }

    // ---------------------------------------------------------------- досье

    fun dossier(user: CurrentUser, id: UUID): Dossier {
        val app = applications.findById(id)?.takeIf { it.status != ApplicationStatus.DRAFT } ?: throw NotFoundException("Заявка не найдена")
        val product = app.productId?.let(products::findById)
        val stored = assessments.sources(app.id)
        fun <T> ok(source: SourceCode, type: Class<T>): T? =
            stored.firstOrNull { it.source == source && it.status == "OK" }?.payload?.let { json.read(it, type) }
        val decisions = assessments.decisions(app.id)
        val latestSystem = decisions.lastOrNull { it.decidedBy == "SYSTEM" }
        val recommended = latestSystem?.let { json.tree(it.metrics).get("offer") }?.takeIf { it.isObject }?.let {
            json.mapper.treeToValue(it, OfferTerms::class.java)
        }
        val scoring = assessments.latestScoring(app.id)
        val employeeNames = decisions.mapNotNull { it.employeeId }.distinct().associateWith { users.findById(it)?.fullName }
        val assignee = app.assigneeId?.let(users::findById)
        val offer = assessments.latestOffer(app.id)?.takeIf { it.state != "WITHDRAWN" }
        val info = assessments.latestInfoRequest(app.id)
        val contract = contracts.findByApplication(app.id)

        return Dossier(
            application = DossierApplication(
                app.id, app.number, app.status, app.status.title, product?.code, product?.name, product?.baseRate,
                product?.minAmount, product?.maxAmount, product?.minTermMonths, product?.maxTermMonths, product?.autoDecisionLimit,
                app.amount, app.termMonths, app.purpose?.title, app.purposeDescription, json.tree(app.form), app.bkiConsentAt,
                app.submittedAt, assignee?.fullName, app.assigneeId, app.version,
            ),
            company = companyService.view(app.companyId),
            taxpayer = ok(SourceCode.PB, TaxpayerData::class.java),
            statements = ok(SourceCode.GIRBO, StatementsData::class.java),
            creditReport = ok(SourceCode.BKI, BkiReportData::class.java),
            turnover = ok(SourceCode.ABS, TurnoverData::class.java),
            sources = stored.map {
                SourceView(it.source, it.source.title, it.status, SOURCE_STATUS[it.status] ?: it.status, it.latencyMs, it.error, it.createdAt)
            },
            scoring = scoring?.let {
                val grade = Grade.valueOf(it.grade)
                ScoringView(it.score, it.grade, it.pd, grade.qualityCategory, it.modelVersion,
                    json.readList(it.factors, Factor::class.java), it.createdAt)
            },
            decisions = decisions.map {
                DecisionBankView(it.id, it.outcome, it.decidedBy, it.employeeId?.let(employeeNames::get), it.policyVersion,
                    it.recommendation, json.readList(it.reasons, Reason::class.java), it.clientMessage, json.tree(it.metrics),
                    it.comment, it.createdAt)
            },
            recommendedOffer = recommended,
            offer = offer?.let { o ->
                DossierOffer(products.findById(o.productId)?.name ?: "—", o.amount, o.termMonths, o.rate, o.monthlyPayment, o.state, o.expiresAt)
            },
            infoRequest = info?.let {
                InfoRequestBankView(it.question, json.readList(it.requiredDocuments, String::class.java),
                    if (it.requestedBy == "EMPLOYEE") "Специалист" else "Конвейер", it.state, it.answer, it.createdAt, it.answeredAt)
            },
            contract = contract?.let {
                DossierContract(it.number, it.signedAt, it.signatureId, it.documentHash, it.disbursedAt, it.loanAccount,
                    json.readList(it.schedule, ScheduleRow::class.java))
            },
            documents = documents.views(app, user),
            timeline = events.listByApplication(app.id).map(::bankTimelineItem),
            actions = DossierActions(
                canAssign = app.status == ApplicationStatus.MANUAL_REVIEW && app.assigneeId != user.id,
                canDecide = app.status == ApplicationStatus.MANUAL_REVIEW,
                canRequestInfo = Transitions.allowed(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE),
                decisionLimit = if (user.role == Role.HEAD) null else ANALYST_LIMIT,
            ),
        )
    }

    // ---------------------------------------------------------------- действия сотрудника

    @Transactional
    fun assign(user: CurrentUser, id: UUID): Dossier {
        decisions.assign(user, id)
        return dossier(user, id)
    }

    @Transactional
    fun decide(user: CurrentUser, id: UUID, r: EmployeeDecisionRequest, idempotencyKey: String): Dossier {
        decisions.decide(user, id, r, idempotencyKey)
        return dossier(user, id)
    }

    @Transactional
    fun requestInfo(user: CurrentUser, id: UUID, r: EmployeeInfoRequest): Dossier {
        decisions.requestInfo(user, id, r)
        return dossier(user, id)
    }

    // ---------------------------------------------------------------- таймлайн для сотрудника

    private fun bankTimelineItem(e: ApplicationEvent): BankTimelineItem {
        val payload = json.tree(e.payload)
        fun text(f: String) = payload.get(f)?.takeIf { it.isString }?.asString()
        val title = when (e.type) {
            EventTypes.DRAFT_CREATED -> "Клиент создал черновик"
            EventTypes.SUBMITTED -> "Клиент отправил заявку"
            EventTypes.CANCELLED -> "Клиент отозвал заявку"
            EventTypes.SOURCES_COLLECTED -> "Получены ответы источников"
            EventTypes.SOURCE_RETRY -> "Источник не ответил — повтор"
            EventTypes.SCORING_COMPLETED -> "Скоринг: ${payload.get("score")?.asInt()} баллов, грейд ${text("grade")}"
            EventTypes.INFO_PROVIDED -> "Клиент ответил на запрос"
            EventTypes.OFFER_ACCEPTED -> "Клиент принял предложение"
            EventTypes.OFFER_DECLINED -> "Клиент отказался от предложения"
            EventTypes.CONTRACT_SIGNED -> "Договор ${text("contractNumber").orEmpty()} подписан ПЭП"
            EventTypes.ASSIGNED -> "Заявку взял(а) в работу: ${text("assignee").orEmpty()}"
            EventTypes.DOCUMENT_UPLOADED -> "Клиент приложил документ ${text("fileName").orEmpty()}"
            EventTypes.DOCUMENT_REMOVED -> "Клиент удалил документ ${text("fileName").orEmpty()}"
            EventTypes.STATUS_CHANGED -> "${e.fromStatus?.title ?: "—"} → ${e.toStatus?.title ?: "—"}"
            else -> e.type
        }
        val description = when (e.type) {
            EventTypes.SOURCES_COLLECTED -> payload.get("sources")?.joinToString(", ") {
                "${it.get("title").asString()}: ${SOURCE_STATUS[it.get("status").asString()]}"
            }
            EventTypes.SOURCE_RETRY -> "${payload.get("sources")?.joinToString { it.asString() }} — попытка ${payload.get("attempt")?.asInt()} из ${payload.get("maxAttempts")?.asInt()}"
            EventTypes.DOCUMENT_UPLOADED -> EventTypes.documentNote(payload)
            else -> text("message")
        }
        val actor = when (e.actorType) {
            ActorType.CLIENT -> "Клиент"
            ActorType.EMPLOYEE -> e.actorName ?: "Сотрудник"
            ActorType.SYSTEM -> "Конвейер"
        }
        return BankTimelineItem(e.id, e.type, title, description, e.createdAt, actor)
    }

    companion object {
        /** Лимит решения кредитного аналитика; выше — только руководитель. */
        val ANALYST_LIMIT: BigDecimal = BankDecisionService.ANALYST_LIMIT
        private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен")
        private val FLAG_TITLES = mapOf(
            "ABOVE_AUTO_LIMIT" to "Сумма выше авто-лимита",
            "SOURCE_UNAVAILABLE" to "БКИ недоступно",
            "GRADE_D" to "Грейд D",
            "FNS_FLAGS" to "Риски по данным ФНС",
            "REVENUE_DISCREPANCY" to "Расхождение выручки",
            "REVENUE_NOT_CONFIRMED" to "Выручка не подтверждена",
            "DOCUMENT_INN_MISMATCH" to "Документ на чужой ИНН",
            "TECHNICAL" to "Техническая ошибка",
        )
    }
}
