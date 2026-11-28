package ru.smartcredit.api.assistant

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.backoffice.DecisionBankView
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.SourceView
import ru.smartcredit.api.integration.SourceCode
import java.time.OffsetDateTime
import java.util.UUID

@Transactional
class DossierSummaryTemplateTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `саммари без скоринга сохраняет пропуски приоритет рисков и вопросы`() {
        val original = dossier()
        val now = OffsetDateTime.now()
        val d = original.copy(
            context = original.context.copy(
                company = original.company.copy(mainActivity = null, businessAgeMonths = null),
                application = original.context.application.copy(details = original.application.copy(amount = null,
                    termMonths = null, productName = null, form = apiJson("""{"collateral":{"type":"EQUIPMENT"}}"""))),
            ),
            sourcesSection = original.sourcesSection.copy(states = SourceCode.entries.map {
                SourceView(it, it.title, "UNAVAILABLE", "Нет ответа", null, null, now)
            }),
        )
        val empty = DossierSummaryTemplate.render(d)
        assertThat(empty.summary).isEqualTo("${d.company.kindTitle}, вид деятельности не указан. Запрошено — на — мес. (продукт не выбран).")
        assertThat(empty.strengths).isEmpty()
        assertThat(empty.risks).containsExactlyElementsOf(d.sources.take(4).map { "Не ответил источник: ${it.title}" })
        assertThat(empty.questions).containsExactly("Подтвердить цель кредита и график поступлений на ближайшие месяцы")

        val reasons = listOf(
            Reason("SOURCE_UNAVAILABLE", "Источник недоступен", ""),
            Reason("SOURCE_UNAVAILABLE", "Источник недоступен", ""),
            Reason("REVENUE_NOT_CONFIRMED", "Выручка не подтверждена", ""),
            Reason("ABOVE_AUTO_LIMIT", "Выше автоматического лимита", ""),
            Reason("FNS_FLAGS", "Признаки риска ФНС", ""),
            Reason("UNKNOWN", "Неизвестная причина", ""),
        )
        val decision = DecisionBankView(1, Outcome.MANUAL_REVIEW, "SYSTEM", null, "test", Outcome.COUNTER_OFFER,
            reasons, "Решение", apiJson("{}"), null, now)
        val result = DossierSummaryTemplate.render(d.copy(credit = d.credit.copy(assessment = d.credit.assessment.copy(decisions = listOf(decision)))))
        assertThat(result.summary).endsWith(" Система рекомендует: одобрить на других условиях.")
        assertThat(result.risks).containsExactly("Источник недоступен", "Выручка не подтверждена", "Выше автоматического лимита", "Признаки риска ФНС")
        assertThat(result.questions).containsExactly(
            "Попросить справки банков об отсутствии просрочек по действующим кредитам",
            "Уточнить выручку за последний год и попросить подтверждающие документы",
            "Запросить документы на залог и подтвердить его стоимость",
        )
        assertThat(result.source).isEqualTo(AnswerSource.TEMPLATE)
    }

    private fun dossier(): Dossier {
        val created = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer ${tokenFor("demo-coffee")}")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1000000,"termMonths":12,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(apiJson(created).get("id").asString())
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now() where id = :id").param("id", id).update()
        val body = mvc.get("/api/v1/bank/applications/$id") {
            header("Authorization", "Bearer ${tokenFor("analyst")}")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        return mapper.readValue(body, Dossier::class.java)
    }
}
