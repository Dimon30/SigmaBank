package ru.smartcredit.api.assistant

import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.runtime.RuntimeRole
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.common.ApiException
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ClientAssistantTest {
    private val id = UUID.randomUUID()
    private val companyId = UUID.randomUUID()
    private val user = CurrentUser(UUID.randomUUID(), Role.CLIENT, companyId, "Клиент")
    private val applications = mockk<ApplicationRepository>()
    private val access = ApplicationAccess(applications, mockk(relaxUnitFun = true))
    private val parser = mockk<AssistantService>()
    private val service = ClientAssistantService(access, parser)
    private val now = OffsetDateTime.now()
    private val draft = Application(id = id, number = "TEST", companyId = companyId, applicantId = user.id,
        productId = null, status = ApplicationStatus.DRAFT, amount = null, termMonths = null, purpose = null,
        purposeDescription = null, form = "{}", bkiConsentAt = null, submittedAt = null, decidedAt = null,
        assigneeId = null, version = 7, createdAt = now, updatedAt = now)
    private val task = "Нужно 20 млн рублей на станок на пять лет"
    private val safeText = "20 млн; пять лет; Купить оборудование или транспорт"

    @Test
    fun `предложение содержит три цитаты и только проверенные значения`() {
        every { applications.findById(id) } returns draft
        val local = mockk<LlmClient>()
        val cloud = mockk<RouterAiClient>()
        val options = AppProperties(llm = AppProperties.Llm(provider = AppProperties.LlmProvider.ROUTERAI))
        val model = AssistantService(local, TaskReplyParser(Jsonb(JsonMapper.builder().build())), options, cloud)
        every { cloud.chat(any(), safeText, any(), any(), options.llm.parseTimeout) } returns
            """{"purpose":"EQUIPMENT","amount":20000000,"termMonths":60}"""
        val response = ClientAssistantService(access, model).proposal(user, id,
            "$task. Контакт Иван Иванов, ivan@example.com, +7 (912) 345-67-89")
        assertThat(response.version).isEqualTo(7L)
        assertThat(response.source).isEqualTo(AnswerSource.AI)
        assertThat(response.question).isNull()
        assertThat(response.changes).containsExactly(
            ClientAssistantChange(ClientAssistantField.amount, null, "20000000", "20 млн"),
            ClientAssistantChange(ClientAssistantField.termMonths, null, "60", "пять лет"),
            ClientAssistantChange(ClientAssistantField.purposeDescription, null, "На станок", "на станок"),
        )
        verify(exactly = 1) { cloud.chat(any(), safeText, any(), any(), any()) }
        verify(exactly = 0) { local.chat(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `выдуманное значение модели заменяется подтверждёнными фактами`() {
        every { applications.findById(id) } returns draft.copy(amount = BigDecimal("15000000.00"))
        every { parser.parseDraftEvidence(any()) } returns ParsedTask(Purpose.CONTRACT, null, BigDecimal.ONE, 12, AnswerSource.AI)
        val response = service.proposal(user, id, task)
        assertThat(response.source).isEqualTo(AnswerSource.TEMPLATE)
        assertThat(response.changes.first()).isEqualTo(ClientAssistantChange(ClientAssistantField.amount, "15000000", "20000000", "20 млн"))
    }

    @Test
    fun `неоднозначные и неполные запросы возвращают один вопрос без правок`() {
        every { applications.findById(id) } returns draft
        val asks = listOf("Станок стоит 22 млн, своих 2 млн, срок пять лет", "Нужно 10 млн или 20 млн на пять лет",
            "Нужно 18–20 млн на 3 года", "Нужно 20 млн на 2 года или 3 года", "Нужно 20 млн на станок",
            "Нужно 20 млн долларов на пять лет", "Нужно 20 млн на 999 месяцев", "Нужно -5 млн на пять лет",
            "Нужно 1000000000 рублей на 24 мес.", "Станок на два с половиной года",
            "Цена станка 22 млн, срок 36 месяцев", "Собственные средства 2 млн, кредит нужен на 5 лет",
            "Платёж 200 тыс рублей на протяжении 2 лет", "20 млн на станок, срок поставки 6 месяцев",
            "На кредит 50 тыс в месяц, на 3 года", "Есть 2 млн, кредит нужен на 3 года",
            "На руках 2 млн. Срок кредита 3 года", "Продали товары на 2 млн, кредит нужен на 3 года",
            "Кредит 20 млн рублей, гарантия производителя на 24 месяца",
            "Кредит 20 млн рублей, окупаемость станка пять лет")
        for (ask in asks) {
            val response = service.proposal(user, id, ask)
            assertThat(response.question).describedAs(ask).isNotBlank()
            assertThat(response.changes).isEmpty()
        }
        verify(exactly = 0) { parser.parseDraftEvidence(any()) }
    }

    @Test
    fun `конкретная замена неоднозначного текста даёт предложение без повторного вопроса`() {
        every { applications.findById(id) } returns draft
        every { parser.parseDraftEvidence(any()) } answers { TaskParser.parse(firstArg<DraftRequestEvidence>().modelInput()) }
        assertThat(service.proposal(user, id, "2 или 4 млн для станка, срок 24 месяца").question).isNotNull()
        val corrected = service.proposal(user, id, "Сумма кредита 4 млн для станка, срок 24 месяца")
        assertThat(corrected.question).isNull()
        assertThat(corrected.changes.map { it.after }).containsExactly("4000000", "24", "Для станка")
        val withPayment = service.proposal(user, id, "На кредит 50 тыс в месяц. Кредит 4 млн для станка, срок 24 месяца")
        assertThat(withPayment.changes).isEqualTo(corrected.changes)
    }

    @Test
    fun `выбирает явно названные сумму и срок кредита среди цены станка и срока поставки`() {
        every { applications.findById(id) } returns draft
        every { parser.parseDraftEvidence(any()) } answers { TaskParser.parse(firstArg<DraftRequestEvidence>().modelInput()) }
        val text = "Цена станка 22 млн, собственных 2 млн. Кредит 20 млн. Срок поставки 6 месяцев, срок кредита 5 лет"
        val response = service.proposal(user, id, text)
        assertThat(response.question).isNull()
        assertThat(response.changes.single { it.field == ClientAssistantField.amount }.after).isEqualTo("20000000")
        assertThat(response.changes.single { it.field == ClientAssistantField.termMonths }.after).isEqualTo("60")
    }

    @Test
    fun `если Ollama не ответила или ответ испорчен сохраняется подтверждаемая подсказка`() {
        every { applications.findById(id) } returns draft
        val llm = mockk<LlmClient>()
        val props = AppProperties()
        val json = Jsonb(JsonMapper.builder().build())
        val realService = ClientAssistantService(access, AssistantService(llm, TaskReplyParser(json), props, mockk()))
        every { llm.chat(any(), safeText, any(), any(), props.llm.parseTimeout) } returns null andThen "ошибка"
        repeat(2) {
            val result = realService.proposal(user, id, task)
            assertThat(result.source).isEqualTo(AnswerSource.TEMPLATE)
            assertThat(result.changes.map { it.after }).containsExactly("20000000", "60", "На станок")
        }
    }

    @Test
    fun `при настоящем сетевом таймауте используется шаблон`() {
        every { applications.findById(id) } returns draft
        val releaseChat = CountDownLatch(1)
        val enteredChat = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        for (path in listOf("/api/tags", "/api/show")) {
            server.createContext(path) { exchange ->
                exchange.sendResponseHeaders(200, 2)
                exchange.responseBody.use { it.write("{}".toByteArray()) }
            }
        }
        server.createContext("/api/chat") { exchange ->
            enteredChat.countDown()
            releaseChat.await(5, TimeUnit.SECONDS)
            exchange.close()
        }
        server.start()
        try {
            val props = AppProperties(llm = AppProperties.Llm(baseUrl = "http://127.0.0.1:" + server.address.port,
                parseTimeout = Duration.ofMillis(200)))
            val json = Jsonb(JsonMapper.builder().build())
            val llm = LlmClient(props, json, mockk<RuntimeMetrics>(relaxed = true), RuntimeRole(), mockk())
            val helper = ClientAssistantService(access, AssistantService(llm, TaskReplyParser(json), props, mockk()))
            val response = helper.proposal(user, id, task)
            assertThat(enteredChat.count).isZero()
            assertThat(response.source).isEqualTo(AnswerSource.TEMPLATE)
            assertThat(response.changes.map { it.after }).containsExactly("20000000", "60", "На станок")
        } finally {
            releaseChat.countDown()
            server.stop(0)
        }
    }

    @Test
    fun `сохраняет согласованные поля при изменении одного значения с выключенной моделью`() {
        every { applications.findById(id) } returns draft.copy(amount = BigDecimal("2000000.00"), termMonths = 12)
        every { parser.parseDraftEvidence(match { it.modelInput() == "18 месяцев" }) } returns TaskParser.parse("18 месяцев")
        val result = service.proposal(user, id, "Изменить только срок на 18 месяцев")
        assertThat(result.changes).containsExactly(ClientAssistantChange(ClientAssistantField.termMonths, "12", "18", "18 месяцев"))
        assertThat(result.source).isEqualTo(AnswerSource.TEMPLATE)
    }

    @Test
    fun `отзывает предложение при изменении версии статуса или авторства во время генерации`() {
        every { parser.parseDraftEvidence(any()) } answers { TaskParser.parse(firstArg<DraftRequestEvidence>().modelInput()) }
        every { applications.findById(id) } returns draft andThen draft.copy(version = 8)
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(ConflictException::class.java)
        every { applications.findById(id) } returns draft andThen draft.copy(status = ApplicationStatus.SUBMITTED)
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(ConflictException::class.java)
        every { applications.findById(id) } returns draft andThen draft.copy(applicantId = UUID.randomUUID())
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `после отправки или отмены черновика нельзя получить предложение`() {
        for (status in listOf(ApplicationStatus.SUBMITTED, ApplicationStatus.CANCELLED)) {
            every { applications.findById(id) } returns draft.copy(status = status)
            assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(ConflictException::class.java)
        }
        verify(exactly = 0) { parser.parseDraftEvidence(any()) }
    }

    @Test
    fun `доступ к помощнику требует клиентской роли своей компании и авторства заявки`() {
        for (role in listOf(Role.SALES_AGENT, Role.UNDERWRITER, Role.HEAD)) {
            assertThatThrownBy { service.proposal(user.copy(role = role), id, task) }
                .isInstanceOfSatisfying(ApiException::class.java) { assertThat(it.status.value()).isEqualTo(403) }
        }
        verify(exactly = 0) { applications.findById(any()) }
        every { applications.findById(id) } returns draft
        for (other in listOf(user.copy(companyId = UUID.randomUUID()), user.copy(companyId = null), user.copy(id = UUID.randomUUID()))) {
            assertThatThrownBy { service.proposal(other, id, task) }.isInstanceOf(NotFoundException::class.java)
        }
        verify(exactly = 0) { parser.parseDraftEvidence(any()) }
    }
}
