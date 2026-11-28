package ru.smartcredit.api.assistant

import ru.smartcredit.api.product.CreditInputPolicy
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal

internal data class QuotedValue<T>(val value: T, val quote: String)

/** Для каждого предлагаемого поля нужна однозначная цитата из текущего запроса. */
internal data class DraftRequestEvidence(
    val amount: QuotedValue<BigDecimal>?,
    val term: QuotedValue<Int>?,
    val purpose: QuotedValue<Purpose>?,
    val question: String?,
) {
    /** В модель передаются только распознанные числа с единицами и название категории из каталога. */
    fun modelInput(): String = listOfNotNull(amount?.quote, term?.quote, purpose?.value?.title).joinToString("; ")

    companion object {
        private val wordNumbers = mapOf("один" to 1, "одну" to 1, "два" to 2, "две" to 2, "три" to 3,
            "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10)
        private val scales = Regex(
            """(?<![\p{L}\d.,])([-−]?\d+(?:[\p{Zs}]\d{3})*(?:[.,]\d+)?)\s*(млн|миллион(?:а|ов)?|тыс(?:яч[аиу]?)?\.?|руб(?:ля|лей|ль)?\.?|₽|р\.)(?![\p{L}\d])""",
            RegexOption.IGNORE_CASE,
        )
        private val durations = Regex(
            """(?<![\p{L}\d.,])([-−]?\d+(?:[.,]\d+)?|""" + wordNumbers.keys.joinToString("|") +
                """)\s*(год(?:а)?|лет|месяц(?:а|ев)?|мес\.?)(?!\p{L})|(?<!\p{L})(полгода|полтора\s+года|на\s+год)(?!\p{L})""",
            RegexOption.IGNORE_CASE,
        )
        private val otherMoney = Regex(
            """(?U)собственн|свои[хм]?|накоплен|в\s+наличии|на\s+руках|\bесть\b|имеем|располагаем|плат[её]ж|платим|плачу|погаша[юе]|взнос|бюджет|цен[ауые]|стоит|стоимост|предоплат|аванс|выручк|доход|прибыл|ежемесячн|в\s+(?:месяц|неделю|квартал)|/\s*мес""",
            RegexOption.IGNORE_CASE,
        )
        private val otherDuration = Regex(
            """поставк|доставк|окупаем|гаранти|отсрочк|эксплуатац|возраст|существу|работаем|привез|рассрочк|аренд|монтаж|строительств|выручка за""",
            RegexOption.IGNORE_CASE,
        )
        private val amountLabel = Regex("""(?U)\b(?:сумм[ау](?:\s+кредита)?|кредит(?:\s+на)?|занять|нужн[оы]|требуется|запрашиваем|просит)\s*[:=—-]?\s*$""", RegexOption.IGNORE_CASE)
        private val pricePrefix = Regex("""(?U)\bза\s*$""", RegexOption.IGNORE_CASE)
        private val punctuation = charArrayOf(',', ';', '.', '!', '?', '\n')
        private val termLabel = Regex("""(?:срок\s+(?:кредита|кредитования|погашения)|кредит\s+на)\s*[:=—-]?\s*$""", RegexOption.IGNORE_CASE)
        private val foreignCurrency = Regex("""доллар|евро|юан|тенге|[$€¥]|\b(?:usd|eur|cny)\b""", RegexOption.IGNORE_CASE)
        private val uncertainTerms = Regex(
            """(?U)половин|примерно|около|приблизительн|возможно|неизвестно|\?|\bили\b|\bне\s+(?:(?:на|более|менее)\s+)?\d|(?:от|до)\s+\d""",
            RegexOption.IGNORE_CASE,
        )
        private val maxAmount = CreditInputPolicy.MAX_AMOUNT.toBigDecimal()

        fun read(text: String): DraftRequestEvidence {
            val money = scales.findAll(text).toList()
            val times = durations.findAll(text).toList()
            val amount = loanAmount(text, money)
            val term = choose(text, times, otherDuration, termLabel, ::term)
            val purposes = TaskParser.purposeMentions(text)
            val otherText = durations.replace(scales.replace(text, " "), " ")
            val question = when {
                money.isNotEmpty() && (amount == null || foreignCurrency.containsMatchIn(text)) ->
                    "Какая точная сумма кредита нужна в рублях?"
                times.isNotEmpty() && term == null -> "На какой срок нужен сам кредит в месяцах?"
                purposes.size > 1 -> "Какую одну цель кредита указать в черновике?"
                otherText.any(Char::isDigit) || uncertainTerms.containsMatchIn(text) ->
                    "Укажите одним сообщением точную сумму кредита в рублях и срок."
                else -> null
            }
            return DraftRequestEvidence(amount, term,
                purposes.singleOrNull()?.let { (purpose, quote) -> QuotedValue(purpose, quote) }, question)
        }

        private fun loanAmount(text: String, matches: List<MatchResult>): QuotedValue<BigDecimal>? {
            val candidates = mutableListOf<QuotedValue<BigDecimal>>()
            for ((index, match) in matches.withIndex()) {
                val start = maxOf(text.lastIndexOfAny(punctuation, match.range.first - 1) + 1,
                    matches.getOrNull(index - 1)?.range?.last?.plus(1) ?: 0)
                val endOfClause = text.indexOfAny(punctuation, match.range.last + 1)
                val end = minOf(if (endOfClause >= 0) endOfClause else text.length,
                    matches.getOrNull(index + 1)?.range?.first ?: text.length)
                val left = text.substring(start, match.range.first)
                val right = text.substring(match.range.last + 1, end)
                if (otherMoney.containsMatchIn("$left $right") || pricePrefix.containsMatchIn(left)) continue
                if (left.isNotBlank() && !amountLabel.containsMatchIn(left)) return null
                candidates += amount(match) ?: return null
            }
            return candidates.distinctBy { it.value }.singleOrNull()
        }

        /** При наличии других денежных величин или сроков требуется явная метка у параметра кредита. */
        private fun <T> choose(text: String, matches: List<MatchResult>, other: Regex, label: Regex,
                               convert: (MatchResult) -> QuotedValue<T>?): QuotedValue<T>? {
            val candidates = if (other.containsMatchIn(text)) {
                val explicit = matches.filter { label.containsMatchIn(text.take(it.range.first)) }
                val extra = matches - explicit.toSet()
                if (extra.any { match ->
                    val from = text.take(match.range.first).indexOfLast { it in ",;.!?" } + 1
                    val to = text.indexOfAny(charArrayOf(',', ';', '.', '!', '?'), match.range.last + 1)
                    val clause = text.substring(from, if (to >= 0) to else text.length)
                    !other.containsMatchIn(clause)
                }) return null
                explicit
            } else matches
            val values = candidates.map { convert(it) }
            if (values.any { it == null }) return null
            return values.filterNotNull().distinctBy { it.value }.singleOrNull()
        }

        private fun amount(match: MatchResult): QuotedValue<BigDecimal>? {
            val number = match.groupValues[1].filterNot(Char::isWhitespace).replace(',', '.').toBigDecimalOrNull()
                ?: return null
            val unit = match.groupValues[2].lowercase()
            val scale = when {
                unit == "млн" || unit.startsWith("миллион") -> 1_000_000
                unit.startsWith("тыс") -> 1_000
                else -> 1
            }
            val value = number.multiply(scale.toBigDecimal()).stripTrailingZeros()
            return if (value >= BigDecimal.ONE && value <= maxAmount && value.scale() <= 2) QuotedValue(value, match.value) else null
        }

        private fun term(match: MatchResult): QuotedValue<Int>? {
            val months = if (match.groupValues[3].isNotEmpty()) {
                when {
                    match.value.startsWith("полтора", true) -> 18
                    match.value.startsWith("полгода", true) -> 6
                    else -> 12
                }
            } else {
                val numberText = match.groupValues[1].lowercase()
                val count = (numberText.toIntOrNull() ?: wordNumbers[numberText])
                    ?.takeIf { it in 1..CreditInputPolicy.MAX_TERM_MONTHS } ?: return null
                if (match.groupValues[2].startsWith("мес", true)) count else count * 12
            }
            return if (months in 1..CreditInputPolicy.MAX_TERM_MONTHS) QuotedValue(months, match.value) else null
        }
    }
}
