package ru.smartcredit.api.backoffice

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationEvent
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ClientTimeline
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
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.document.DocumentQueryService
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ScheduleRow
import java.time.OffsetDateTime
import java.util.UUID

/** Очередь и досье банка. Чтение профиля компании при необходимости обновляет сведения реестра. */
@Service
class BankQueryService(
    private val applications: ApplicationRepository,
    private val events: EventRepository,
    private val assessments: AssessmentRepository,
    private val companyService: CompanyService,
    private val products: ProductRepository,
    private val contracts: ContractRepository,
    private val users: UserRepository,
    private val jdbc: JdbcClient,
    private val json: Jsonb,
    private val documents: DocumentQueryService,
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
                decisionLimit = if (user.role == Role.HEAD) null else BankDecisionService.ANALYST_LIMIT,
            ),
        )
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
            EventTypes.DOCUMENT_UPLOADED -> ClientTimeline.documentNote(payload)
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
