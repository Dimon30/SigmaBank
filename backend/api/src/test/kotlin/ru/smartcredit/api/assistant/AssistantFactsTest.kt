package ru.smartcredit.api.assistant

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.ClientStage
import ru.smartcredit.api.application.query.ApplicationView
import ru.smartcredit.api.application.query.DecisionView
import ru.smartcredit.api.application.query.InfoRequestView
import ru.smartcredit.api.application.query.OfferView
import ru.smartcredit.api.application.query.ProductBrief
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.backoffice.DecisionBankView
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.DossierApplication
import ru.smartcredit.api.backoffice.SourceView
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyView
import ru.smartcredit.api.document.DocumentCheck
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.product.Repayment
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.OffsetDateTime

class AssistantFactsTest {
    private val json = Jsonb(JsonMapper.builder().build())
    private val at = OffsetDateTime.parse("2026-11-26T10:00:00Z")
    private val privateText = "ИНН 0199100220, +7 (912) 345-67-89, n.lebedev@example.com"

    @Test
    fun `клиентские факты содержат только публичные поля и редактируют решение и запрос`() {
        val decision = DecisionView(Outcome.APPROVED, privateText, listOf(privateText), at)
        val request = InfoRequestView(1, privateText, listOf(privateText), "OPEN", null, true, at)
        val facts = ApplicationAssistantFacts.read(application(decision, request = request))
        val body = json.write(facts)
        assertThat(facts.keys).containsExactly("статус", "описание статуса", "следующий шаг", "продукт", "запрошено",
            "срок, мес.", "решение", "предложение банка", "запрос банка")
        assertThat(body).doesNotContain("0199100220", "912", "n.lebedev@example.com")
        assertThat(body).contains("…", "Проверяем сведения", "Тестовый кредит")
        assertThat(ApplicationAssistantFacts.read(application(request = request.copy(state = "ANSWERED")))["запрос банка"]).isNull()
    }

    @Test
    fun `банковские факты не включают реквизиты сотрудника и файла а причины и сверки редактируются`() {
        val app = mockk<DossierApplication> {
            every { productName } returns "Кредит"
            every { amount } returns BigDecimal("1000000")
            every { termMonths } returns 12
            every { purposeTitle } returns "Оборудование"
            every { statusTitle } returns "Рассмотрение"
        }
        val company = mockk<CompanyView> {
            every { kindTitle } returns "Юридическое лицо"
            every { businessAgeMonths } returns 36
            every { mainActivity } returns null
        }
        val document = mockk<DocumentView> {
            every { kindTitle } returns "ОФР"
            every { year } returns 2025
            every { statusTitle } returns "Распознан"
            every { checks } returns listOf(DocumentCheck(false, privateText), DocumentCheck(true, "Успешная сверка"))
        }
        val decision = DecisionBankView(1, Outcome.MANUAL_REVIEW, "EMPLOYEE", "Секретный сотрудник", "test", null,
            listOf(Reason("TEST", privateText, "Причина")), "Сообщение", json.tree("{}"), "Внутренний комментарий", at)
        val dossier = mockk<Dossier> {
            every { application } returns app
            every { this@mockk.company } returns company
            every { scoring } returns null
            every { decisions } returns listOf(decision)
            every { creditReport } returns null
            every { sources } returns listOf(SourceView(SourceCode.BKI, "БКИ", "UNAVAILABLE", "недоступен", 1, privateText, at))
            every { documents } returns listOf(document)
        }
        val facts = DossierAssistantFacts.read(dossier)
        val body = json.write(facts)
        assertThat(facts.keys).containsExactly("заявка", "компания", "скоринг", "решение системы", "кредитная история", "источники", "документы")
        assertThat(body).doesNotContain("0199100220", "912", "n.lebedev@example.com", "Секретный сотрудник", "Внутренний комментарий", "Успешная сверка")
        assertThat(json.tree(body).get("документы").get(0).get("сверка").size()).isEqualTo(1)
        assertThat(body).contains("БКИ: недоступен", "…")
    }

    @Test
    fun `шаблон клиента сохраняет порядок двух причин активного предложения и следующего шага`() {
        val decision = DecisionView(Outcome.APPROVED, "Решение", listOf("Первая...", "Вторая.", "Третья"), at)
        val offer = OfferView(1, "TEST", "Кредит", BigDecimal("1000000"), 12, BigDecimal("20"), BigDecimal("100000"),
            BigDecimal("1200000"), BigDecimal("200000"), "ACTIVE", at, emptyList())
        assertThat(ApplicationExplanationTemplate.render(application(decision, offer))).isEqualTo(
            "Проверяем сведения. Главное: Первая; Вторая. Банк предлагает 1 000 000 ₽ на 12 мес. под 20% — платёж 100 000 ₽ в месяц. Что дальше: Дождитесь решения.",
        )
        assertThat(ApplicationExplanationTemplate.render(application(offer = offer.copy(state = "WITHDRAWN"))))
            .isEqualTo("Проверяем сведения. Что дальше: Дождитесь решения.")
    }

    private fun application(decision: DecisionView? = null, offer: OfferView? = null, request: InfoRequestView? = null): ApplicationView = mockk {
        every { stage } returns ClientStage("CHECKING", "Проверяем сведения", "Проверяем сведения...", false, "Дождитесь решения...")
        every { product } returns ProductBrief("TEST", "Тестовый кредит", BigDecimal("20"), Repayment.ANNUITY)
        every { amount } returns BigDecimal("1000000")
        every { termMonths } returns 12
        every { this@mockk.decision } returns decision
        every { this@mockk.offer } returns offer
        every { infoRequest } returns request
    }
}
