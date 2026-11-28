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
import ru.smartcredit.api.salesagent.SalesCard
import ru.smartcredit.api.salesagent.SalesPhase
import ru.smartcredit.api.salesagent.SalesPortfolio
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SalesAssistantTest {
    private val id = UUID.randomUUID()
    private val user = CurrentUser(UUID.randomUUID(), Role.SALES_AGENT, null, "Агент")
    private val portfolio = mockk<SalesPortfolio>()
    private val parser = mockk<AssistantService>()
    private val service = SalesAssistantService(portfolio, parser)
    private val draft = SalesCard(id, "TEST", "Компания клиента", ApplicationStatus.DRAFT, "Черновик",
        SalesPhase.EDITING, 7, null, null, null, "Личный комментарий", OffsetDateTime.now().plusDays(1), "Подготовьте условия")
    private val task = "Нужно 20 млн рублей на станок на пять лет"
    private val safeText = "20 млн; пять лет; Купить оборудование или транспорт"

    @Test
    fun `предложение содержит три цитаты и только проверенные значения`() {
        every { portfolio.card(user, id) } returns draft
        every { parser.parseSales(safeText) } returns ParsedTask(Purpose.EQUIPMENT, Purpose.EQUIPMENT.title,
            BigDecimal("20000000"), 60, AnswerSource.AI)
        val response = service.proposal(user, id, "$task. Контакт Иван Иванов, ivan@example.com, +7 (912) 345-67-89")
        assertThat(response.version).isEqualTo(7L)
        assertThat(response.source).isEqualTo(AnswerSource.AI)
        assertThat(response.question).isNull()
        assertThat(response.changes).containsExactly(
            SalesAssistantChange(SalesAssistantField.amount, null, "20000000", "20 млн"),
            SalesAssistantChange(SalesAssistantField.termMonths, null, "60", "пять лет"),
            SalesAssistantChange(SalesAssistantField.purposeDescription, null, "На станок", "на станок"),
        )
        verify(exactly = 1) { parser.parseSales(safeText) }
    }

    @Test
    fun `выдуманное значение модели заменяется подтверждёнными фактами`() {
        every { portfolio.card(user, id) } returns draft.copy(amount = BigDecimal("15000000.00"))
        every { parser.parseSales(any()) } returns ParsedTask(Purpose.CONTRACT, null, BigDecimal.ONE, 12, AnswerSource.AI)
        val response = service.proposal(user, id, task)
        assertThat(response.source).isEqualTo(AnswerSource.TEMPLATE)
        assertThat(response.changes.first()).isEqualTo(SalesAssistantChange(SalesAssistantField.amount, "15000000", "20000000", "20 млн"))
    }

    @Test
    fun `неоднозначные и неполные запросы возвращают один вопрос без правок`() {
        every { portfolio.card(user, id) } returns draft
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
        verify(exactly = 0) { parser.parseSales(any()) }
    }

    @Test
    fun `конкретная замена неоднозначного текста даёт предложение без повторного вопроса`() {
        every { portfolio.card(user, id) } returns draft
        every { parser.parseSales(any()) } answers { TaskParser.parse(firstArg()) }
        assertThat(service.proposal(user, id, "2 или 4 млн для станка, срок 24 месяца").question).isNotNull()
        val corrected = service.proposal(user, id, "Сумма кредита 4 млн для станка, срок 24 месяца")
        assertThat(corrected.question).isNull()
        assertThat(corrected.changes.map { it.after }).containsExactly("4000000", "24", "Для станка")
        val withPayment = service.proposal(user, id, "На кредит 50 тыс в месяц. Кредит 4 млн для станка, срок 24 месяца")
        assertThat(withPayment.changes).isEqualTo(corrected.changes)
    }

    @Test
    fun `выбирает явно названные сумму и срок кредита среди цены станка и срока поставки`() {
        every { portfolio.card(user, id) } returns draft
        every { parser.parseSales(any()) } answers { TaskParser.parse(firstArg()) }
        val text = "Цена станка 22 млн, собственных 2 млн. Кредит 20 млн. Срок поставки 6 месяцев, срок кредита 5 лет"
        val response = service.proposal(user, id, text)
        assertThat(response.question).isNull()
        assertThat(response.changes.single { it.field == SalesAssistantField.amount }.after).isEqualTo("20000000")
        assertThat(response.changes.single { it.field == SalesAssistantField.termMonths }.after).isEqualTo("60")
    }

    @Test
    fun `если Ollama не ответила или ответ испорчен сохраняется подтверждаемая подсказка`() {
        every { portfolio.card(user, id) } returns draft
        val llm = mockk<LlmClient>()
        val props = AppProperties()
        val json = Jsonb(JsonMapper.builder().build())
        val realService = SalesAssistantService(portfolio, AssistantService(llm, TaskReplyParser(json), props, mockk()))
        every { llm.chat(any(), safeText, any(), any(), props.llm.parseTimeout) } returns null andThen "ошибка"
        repeat(2) {
            val result = realService.proposal(user, id, task)
            assertThat(result.source).isEqualTo(AnswerSource.TEMPLATE)
            assertThat(result.changes.map { it.after }).containsExactly("20000000", "60", "На станок")
        }
    }

    @Test
    fun `при настоящем сетевом таймауте используется шаблон`() {
        every { portfolio.card(user, id) } returns draft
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
            val helper = SalesAssistantService(portfolio, AssistantService(llm, TaskReplyParser(json), props, mockk()))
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
        every { portfolio.card(user, id) } returns draft.copy(amount = BigDecimal("2000000.00"), termMonths = 12)
        every { parser.parseSales("18 месяцев") } returns TaskParser.parse("18 месяцев")
        val result = service.proposal(user, id, "Изменить только срок на 18 месяцев")
        assertThat(result.changes).containsExactly(SalesAssistantChange(SalesAssistantField.termMonths, "12", "18", "18 месяцев"))
        assertThat(result.source).isEqualTo(AnswerSource.TEMPLATE)
    }

    @Test
    fun `отзывает предложение при изменении версии или прав во время генерации`() {
        every { parser.parseSales(any()) } answers { TaskParser.parse(firstArg()) }
        every { portfolio.card(user, id) } returns draft andThen draft.copy(version = 8)
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(ConflictException::class.java)
        every { portfolio.card(user, id) } returns draft andThenThrows NotFoundException("Заявка недоступна")
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `после передачи на проверку доступна только подсказка о статусе`() {
        every { portfolio.card(user, id) } returns draft.copy(phase = SalesPhase.REVIEW, nextStep = "Клиент проверяет условия")
        assertThat(service.status(user, id)).isEqualTo(SalesAssistantStatus(7L, "Черновик", "Клиент проверяет условия"))
        assertThatThrownBy { service.proposal(user, id, task) }.isInstanceOf(ConflictException::class.java)
        verify(exactly = 0) { parser.parseSales(any()) }
    }
}
