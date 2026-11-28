package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.salesagent.SalesCard
import ru.smartcredit.api.salesagent.SalesPortfolio
import java.math.BigDecimal
import java.util.UUID

enum class SalesAssistantField { amount, termMonths, purposeDescription }
data class SalesAssistantChange(val field: SalesAssistantField, val before: String?, val after: String, val source: String)
data class SalesAssistantProposal(val version: Long, val changes: List<SalesAssistantChange>, val question: String?, val source: AnswerSource)
data class SalesAssistantStatus(val version: Long, val status: String, val nextStep: String)

@Service
class SalesAssistantService(private val portfolio: SalesPortfolio, private val assistant: AssistantService) {
    fun status(user: CurrentUser, id: UUID): SalesAssistantStatus {
        val card = portfolio.card(user, id)
        return SalesAssistantStatus(card.version, card.statusTitle, card.nextStep)
    }

    fun proposal(user: CurrentUser, id: UUID, text: String): SalesAssistantProposal {
        val card = editable(user, id)
        val task = text.trim()
        if (task.length !in 3..1000) throw BadRequestException("TASK_LENGTH", "Опишите задачу текстом от 3 до 1000 символов")
        val facts = SalesRequestEvidence.read(Redact.text(task))
        val question = when {
            facts.question != null -> facts.question
            facts.amount == null && card.amount == null -> "Какая сумма кредита нужна в рублях?"
            facts.term == null && card.termMonths == null -> "На какой срок нужен кредит?"
            facts.modelInput().isEmpty() -> "Что изменить в черновике? Укажите сумму в рублях, срок или цель кредита."
            else -> null
        }
        if (question != null) return SalesAssistantProposal(card.version, emptyList(), question, AnswerSource.TEMPLATE)

        val parsed = assistant.parseSales(facts.modelInput())
        val source = if (facts.matches(parsed)) parsed.source else AnswerSource.TEMPLATE
        // Пока Ollama готовила ответ, клиент мог изменить версию или отозвать доступ.
        val current = editable(user, id)
        if (current.version != card.version) throw ConflictException("VERSION_CONFLICT", "Черновик изменился. Подготовьте предложение ещё раз.")
        return SalesAssistantProposal(current.version, changes(current, facts), null, source)
    }

    private fun editable(user: CurrentUser, id: UUID): SalesCard {
        val card = portfolio.card(user, id)
        if (!card.canEdit) throw ConflictException("DRAFT_NOT_EDITABLE", "Подготовка изменений доступна, пока черновик находится у агента")
        return card
    }

    private fun SalesRequestEvidence.matches(parsed: ParsedTask): Boolean =
        amount?.value?.plain() == parsed.amount?.plain() && term?.value == parsed.termMonths && purpose?.value == parsed.purpose

    private fun changes(card: SalesCard, facts: SalesRequestEvidence): List<SalesAssistantChange> = buildList {
        fun include(field: SalesAssistantField, before: String?, after: String, quote: String) {
            if (before != after) add(SalesAssistantChange(field, before, after, quote))
        }
        facts.amount?.let { include(SalesAssistantField.amount, card.amount?.plain(), it.value.plain(), it.quote) }
        facts.term?.let { include(SalesAssistantField.termMonths, card.termMonths?.toString(), it.value.toString(), it.quote) }
        facts.purpose?.let { include(SalesAssistantField.purposeDescription, card.purposeDescription, it.quote.replaceFirstChar(Char::uppercase), it.quote) }
    }

    private fun BigDecimal.plain(): String = stripTrailingZeros().toPlainString()
}
