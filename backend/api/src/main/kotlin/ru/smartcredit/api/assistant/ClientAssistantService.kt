package ru.smartcredit.api.assistant

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.isApplicant
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal
import java.util.UUID

enum class ClientAssistantField { amount, termMonths, purposeDescription }
data class ClientAssistantChange(val field: ClientAssistantField, val before: String?, val after: String, val source: String)
data class ClientAssistantProposal(val version: Long, val changes: List<ClientAssistantChange>, val question: String?, val source: AnswerSource)

@Service
class ClientAssistantService(private val applications: ApplicationAccess, private val assistant: AssistantService) {
    fun proposal(user: CurrentUser, id: UUID, text: String): ClientAssistantProposal {
        val draft = editable(user, id)
        val task = text.trim()
        if (task.length !in 3..1000) throw BadRequestException("TASK_LENGTH", "Опишите задачу текстом от 3 до 1000 символов")
        val facts = DraftRequestEvidence.read(Redact.text(task))
        val question = when {
            facts.question != null -> facts.question
            facts.amount == null && draft.amount == null -> "Какая сумма кредита нужна в рублях?"
            facts.term == null && draft.termMonths == null -> "На какой срок нужен кредит?"
            facts.modelInput().isEmpty() -> "Что изменить в черновике? Укажите сумму в рублях, срок или цель кредита."
            else -> null
        }
        if (question != null) return ClientAssistantProposal(draft.version, emptyList(), question, AnswerSource.TEMPLATE)

        val parsed = assistant.parseDraftEvidence(facts)
        val source = if (facts.matches(parsed)) parsed.source else AnswerSource.TEMPLATE
        // Пока модель готовила ответ, клиент мог изменить условия или отправить черновик.
        val current = editable(user, id)
        if (current.version != draft.version) throw ConflictException("VERSION_CONFLICT", "Черновик изменился. Подготовьте предложение ещё раз.")
        return ClientAssistantProposal(current.version, changes(current, facts), null, source)
    }

    private fun editable(user: CurrentUser, id: UUID): Application {
        if (user.role != Role.CLIENT) throw ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Помощник доступен клиенту")
        val draft = applications.load(user, id)
        if (!draft.isApplicant(user)) throw NotFoundException("Заявка не найдена")
        if (draft.status != ApplicationStatus.DRAFT) throw ConflictException("DRAFT_NOT_EDITABLE", "Предложить изменения можно только в черновике")
        return draft
    }

    private fun DraftRequestEvidence.matches(parsed: ParsedTask): Boolean =
        amount?.value?.plain() == parsed.amount?.plain() && term?.value == parsed.termMonths && purpose?.value == parsed.purpose

    private fun changes(draft: Application, facts: DraftRequestEvidence): List<ClientAssistantChange> = buildList {
        fun include(field: ClientAssistantField, before: String?, after: String, quote: String) {
            if (before != after) add(ClientAssistantChange(field, before, after, quote))
        }
        facts.amount?.let { include(ClientAssistantField.amount, draft.amount?.plain(), it.value.plain(), it.quote) }
        facts.term?.let { include(ClientAssistantField.termMonths, draft.termMonths?.toString(), it.value.toString(), it.quote) }
        facts.purpose?.let { include(ClientAssistantField.purposeDescription, draft.purposeDescription, it.quote.replaceFirstChar(Char::uppercase), it.quote) }
    }

    private fun BigDecimal.plain(): String = stripTrailingZeros().toPlainString()
}
