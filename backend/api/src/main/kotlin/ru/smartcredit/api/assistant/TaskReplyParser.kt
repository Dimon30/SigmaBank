package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.math.RoundingMode

@Service
class TaskReplyParser(private val json: Jsonb) {
    fun read(raw: String): ParsedTask? = runCatching {
        val node = json.tree(AssistantReplyText.extractJson(raw) ?: return@runCatching null)
        val fields = setOf("purpose", "amount", "sum", "termMonths", "term_months", "term")
        if (!node.isObject || node.properties().any { (key, _) -> key !in fields }) return@runCatching null
        fun field(vararg names: String) = names.map { node.path(it) }.firstOrNull { !it.isMissingNode && !it.isNull }
        val purpose = field("purpose")?.asString("")?.uppercase()?.let { p -> Purpose.entries.firstOrNull { it.name == p } }
        val amount = field("amount", "sum")?.takeIf { it.isNumber }?.decimalValue()
            ?.takeIf { it >= BigDecimal(50_000) && it <= BigDecimal(1_000_000_000) }?.setScale(0, RoundingMode.HALF_UP)
        val term = field("termMonths", "term_months", "term")?.takeIf { it.isIntegralNumber }?.asInt()?.takeIf { it in 1..120 }
        if (purpose == null && amount == null && term == null) null
        else ParsedTask(purpose, purpose?.title, amount, term, AnswerSource.AI)
    }.getOrNull()

}
