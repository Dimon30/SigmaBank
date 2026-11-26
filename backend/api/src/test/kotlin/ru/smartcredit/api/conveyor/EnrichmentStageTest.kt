package ru.smartcredit.api.conveyor

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.SourceResultRepository
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.company.Company
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.EntityStatus
import ru.smartcredit.fns.RegistryExtract
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

class EnrichmentStageTest {
    private val applications = mockk<ApplicationRepository>()
    private val transitions = mockk<ApplicationTransitions>(relaxed = true)
    private val events = mockk<EventRepository>(relaxed = true)
    private val tasks = mockk<TaskRepository>(relaxed = true)
    private val companies = mockk<CompanyRepository>(relaxed = true)
    private val registry = mockk<RegistryClient>()
    private val sources = mockk<SourceClients>()
    private val sourceResults = mockk<SourceResultRepository>()
    private val metrics = mockk<RuntimeMetrics>(relaxed = true)
    private val manager = mockk<PlatformTransactionManager>()
    private val props = ConveyorProperties(sourceAttempts = 3, retryBackoff = Duration.ofSeconds(3))
    private val access = EnrichmentAccess(applications)
    private val enrichmentEvents = EnrichmentEvents(events)
    private val tx = TransactionTemplate(manager)
    private val stage = EnrichmentStage(access,
        EnrichmentSources(EnrichmentPlanQuery(companies), RegistryEnrichment(companies, registry), sources, sourceResults, EnrichmentFetcher(sourceResults, metrics)),
        EnrichmentRetry(enrichmentEvents, props, tx), EnrichmentCompletion(access, enrichmentEvents, EnrichmentScoringTransition(transitions), tasks, props, tx))
    private val now = OffsetDateTime.parse("2026-11-25T23:30:00Z")
    private val company = Company(
        id = UUID.randomUUID(), inn = "0199100220", kind = EntityKind.UL, brand = null, ogrn = null, kpp = null,
        fullName = "Тестовая компания", shortName = null, registeredAt = LocalDate.of(2023, 5, 10),
        status = EntityStatus.ACTIVE, statusText = null, regionCode = null, regionName = null, locality = null,
        headName = null, headTitle = null, founders = emptyList(), authorizedCapital = null,
        okvedMain = "25.62", okvedMainName = null, okvedExtra = emptyList(), taxAuthority = null, registrySyncedAt = null,
    )
    private val app = Application(
        id = UUID.randomUUID(), number = "TEST-1", companyId = company.id, applicantId = UUID.randomUUID(),
        productId = UUID.randomUUID(), status = ApplicationStatus.ENRICHMENT, amount = BigDecimal("1000000"),
        termMonths = 24, purpose = null, purposeDescription = null, form = "{}", bkiConsentAt = now,
        submittedAt = now, decidedAt = null, assigneeId = null, version = 0, createdAt = now, updatedAt = now,
    )
    private val task = ConveyorTask(1, app.id, Stage.ENRICH, 1)
    private val stored = linkedMapOf<SourceCode, StoredSourceResult>()
    private val remoteCalls = mutableListOf<SourceCode>()
    private var transactionActive = false
    private var transactionCount = 0

    @BeforeEach
    fun prepare() {
        SourceCode.entries.forEach { stored[it] = result(it, "OK") }
        every { applications.findById(app.id) } returns app
        every { companies.findById(company.id) } returns company
        every { sourceResults.sources(app.id) } answers { stored.values.toList() }
        every { sourceResults.saveSource(app.id, any(), any(), any(), any(), any()) } answers {
            assertThat(transactionActive).isFalse()
            val source = arg<SourceCode>(1)
            stored[source] = result(source, arg(2), arg(5))
        }
        // Настоящий TransactionTemplate вызывает этот менеджер; внешние клиенты проверяют маркер.
        every { manager.getTransaction(any()) } answers {
            assertThat(transactionActive).isFalse()
            transactionActive = true
            transactionCount++
            SimpleTransactionStatus()
        }
        every { manager.commit(any()) } answers {
            assertThat(transactionActive).isTrue()
            transactionActive = false
        }
        every { manager.rollback(any()) } answers { transactionActive = false }
        every { events.append(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            assertThat(transactionActive).isTrue()
            1L
        }
        every { transitions.transition(any(), any(), any(), any(), any(), any()) } answers {
            assertThat(transactionActive).isTrue()
        }
        every { tasks.enqueue(any(), any(), any()) } answers { assertThat(transactionActive).isTrue() }
    }

    @Test
    fun `готовые ответы OK и NOT_FOUND повторно не запрашиваются`() {
        SourceCode.entries.forEachIndexed { index, source ->
            stored[source] = result(source, if (index % 2 == 0) "OK" else "NOT_FOUND")
        }

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify { registry wasNot Called }
        verify { sources wasNot Called }
        verify(exactly = 0) { sourceResults.saveSource(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { metrics.elapsed(any(), any(), any(), any()) }
        verify { transitions.transition(app, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED) }
        verify { tasks.enqueue(app.id, Stage.ASSESS, props.stageDelay) }
        assertThat(transactionCount).isEqualTo(1)
        assertThat(transactionActive).isFalse()
    }

    @Test
    fun `источники запрашиваются по порядку вне транзакции а завершение этапа атомарно`() {
        stored.clear()
        val extract = RegistryExtract(
            kind = EntityKind.UL, inn = company.inn, ogrn = "1200110002740", fullName = "Тестовая компания",
            registeredAt = LocalDate.of(2023, 5, 10),
        )
        every { registry.extract(company.inn) } answers { remote(SourceCode.EGRUL); extract }
        every { companies.applyRegistry(company.id, extract) } answers { assertThat(transactionActive).isFalse() }
        every { sources.taxpayer(company.inn) } answers { remote(SourceCode.PB); SourceResult.NotFound("нет данных ФНС") }
        every { sources.statements(company.inn) } answers { remote(SourceCode.GIRBO); SourceResult.NotFound("нет отчётности") }
        val consent = now.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
        every { sources.creditReport(company.inn, consent) } answers { remote(SourceCode.BKI); SourceResult.NotFound("нет истории") }
        every { sources.turnover(company.inn) } answers { remote(SourceCode.ABS); SourceResult.NotFound("нет счёта") }

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        assertThat(remoteCalls).containsExactly(SourceCode.EGRUL, SourceCode.PB, SourceCode.GIRBO, SourceCode.BKI, SourceCode.ABS)
        verify { companies.applyRegistry(company.id, extract) }
        verify { metrics.elapsed("integration.source", "EGRUL", "ok", any()) }
        verify { metrics.elapsed("integration.source", "BKI", "not_found", any()) }
        verify { transitions.transition(app, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED) }
        verify { tasks.enqueue(app.id, Stage.ASSESS, props.stageDelay) }
        assertThat(transactionCount).isEqualTo(1)
        assertThat(transactionActive).isFalse()
    }

    @Test
    fun `для ИП отсутствие ГИР БО записывается один раз без запроса источника`() {
        every { companies.findById(company.id) } returns company.copy(kind = EntityKind.IP)
        stored.remove(SourceCode.GIRBO)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)
        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify(exactly = 1) {
            sourceResults.saveSource(app.id, SourceCode.GIRBO, "NOT_FOUND", null, 0, "ИП не сдают бухгалтерскую отчётность в ГИР БО")
        }
        verify { sources wasNot Called }
    }

    @ParameterizedTest
    @ValueSource(strings = ["OK", "NOT_FOUND", "UNAVAILABLE"])
    fun `существующий ответ ГИР БО у ИП не перезаписывается`(status: String) {
        every { companies.findById(company.id) } returns company.copy(kind = EntityKind.IP)
        stored[SourceCode.GIRBO] = result(SourceCode.GIRBO, status)

        stage.run(task)

        verify(exactly = 0) { sourceResults.saveSource(app.id, SourceCode.GIRBO, any(), any(), any(), any()) }
        verify { sources wasNot Called }
        assertThat(stored.getValue(SourceCode.GIRBO).status).isEqualTo(status)
    }

    @Test
    fun `недоступный источник повторяется а задержка зависит от номера попытки`() {
        stored[SourceCode.BKI] = result(SourceCode.BKI, "UNAVAILABLE")
        every { sources.creditReport(company.inn, any()) } answers {
            remote(SourceCode.BKI)
            SourceResult.Unavailable("БКИ недоступно")
        }

        assertThat(stage.run(task.copy(attempts = 2))).isEqualTo(
            StageOutcome.RetryLater("Недоступны: BKI", Duration.ofSeconds(6)),
        )

        verify {
            events.append(app, EventTypes.SOURCE_RETRY, ActorType.SYSTEM, null, null, payload = mapOf(
                "sources" to listOf(SourceCode.BKI.title), "attempt" to 2, "maxAttempts" to 3, "nextInSeconds" to 6L,
            ))
        }
        verify(exactly = 0) { transitions.transition(any(), any(), any(), any(), any(), any()) }
        verify { tasks wasNot Called }
        verify(exactly = 1) { applications.findById(app.id) }
        assertThat(remoteCalls).containsExactly(SourceCode.BKI)
        assertThat(transactionCount).isEqualTo(1)
        assertThat(transactionActive).isFalse()
    }

    @ParameterizedTest
    @ValueSource(ints = [3, 4])
    fun `после исчерпания попыток недоступные данные передаются на этап оценки`(attempts: Int) {
        stored[SourceCode.BKI] = result(SourceCode.BKI, "UNAVAILABLE")
        every { sources.creditReport(company.inn, any()) } answers {
            remote(SourceCode.BKI)
            SourceResult.Unavailable("БКИ недоступно")
        }

        assertThat(stage.run(task.copy(attempts = attempts))).isEqualTo(StageOutcome.Done)

        verify(exactly = 0) { events.append(any(), EventTypes.SOURCE_RETRY, any(), any(), any(), any(), any(), any()) }
        verify { events.append(app, EventTypes.SOURCES_COLLECTED, ActorType.SYSTEM, null, null, payload = any()) }
        verify { transitions.transition(app, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED) }
        verify { tasks.enqueue(app.id, Stage.ASSESS, props.stageDelay) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["unavailable", "format"])
    fun `ошибки реестра сохраняются как недоступный источник и приводят к повтору`(error: String) {
        stored.remove(SourceCode.EGRUL)
        every { registry.extract(company.inn) } answers {
            remote(SourceCode.EGRUL)
            if (error == "format") throw SourceDataException("EGRUL", "Неверный формат выписки")
            else throw SourceUnavailableException("EGRUL", "Реестр недоступен")
        }

        assertThat(stage.run(task)).isEqualTo(StageOutcome.RetryLater("Недоступны: EGRUL", props.retryBackoff))

        verify {
            sourceResults.saveSource(app.id, SourceCode.EGRUL, "UNAVAILABLE", null, any(),
                if (error == "format") "Неверный формат выписки" else "Реестр недоступен")
        }
        verify(exactly = 0) { companies.applyRegistry(any(), any()) }
        verify { metrics.elapsed("integration.source", "EGRUL", "unavailable", any()) }
    }

    @Test
    fun `смена статуса во время обогащения не создаёт переход и новую задачу`() {
        var reads = 0
        every { applications.findById(app.id) } answers {
            if (reads++ == 0) app else {
                assertThat(transactionActive).isTrue()
                app.copy(status = ApplicationStatus.CANCELLED, version = 1)
            }
        }

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        assertThat(reads).isEqualTo(2)
        verify { events wasNot Called }
        verify { transitions wasNot Called }
        verify { tasks wasNot Called }
        assertThat(transactionCount).isEqualTo(1)
    }

    @Test
    fun `заявка в другом статусе не запускает обогащение`() {
        every { applications.findById(app.id) } returns app.copy(status = ApplicationStatus.SCORING)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify { companies wasNot Called }
        verify { sourceResults wasNot Called }
        verify { registry wasNot Called }
        verify { sources wasNot Called }
        assertThat(transactionCount).isZero()
    }

    @Test
    fun `отсутствующая заявка сохраняет прежнюю техническую ошибку`() {
        every { applications.findById(app.id) } returns null

        assertThatThrownBy { stage.run(task) }.isInstanceOf(IllegalStateException::class.java)
            .hasMessage("Заявка ${app.id} не найдена")
        assertThat(transactionCount).isZero()
    }

    private fun remote(source: SourceCode) {
        assertThat(transactionActive).isFalse()
        remoteCalls += source
    }

    private fun result(source: SourceCode, status: String, error: String? = null) =
        StoredSourceResult(source, status, null, 0, error, now)
}
