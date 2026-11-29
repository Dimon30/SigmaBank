package ru.smartcredit.api.purchaseoptions.conversation

import ru.smartcredit.api.checkout.OrderLine
import java.math.BigDecimal
import java.util.Locale

/** Only explicit purchase constraints are carried over into the next turn. */
internal object PurchasePreferenceReader {
    private val money = Regex("""(?<![\d.,−-])(\d+(?:[ \u00a0\u202f]\d{3})*(?:[.,]\d{1,2})?)\s*(миллион\p{L}*|млн|тысяч\p{L}*|тыс|руб\p{L}*|₽)(?!\p{L})""")
    private val words = listOf(
        "ноль|нуля", "один|одна|одного", "два|две|двух", "три|трех", "четыре|четырех", "пять|пяти",
        "шесть|шести", "семь|семи", "восемь|восьми", "девять|девяти", "десять|десяти",
    ).flatMapIndexed { number, forms -> forms.split('|').map { it to number.toString() } }.toMap()
    private val numberWord = Regex("""(?<!\p{L})(${words.keys.joinToString("|")})(?!\p{L})""")
    private val ownFunds = Regex("""своих|своими|собственн|свои |взнос|бюджет|влож|внес|внести|выдел|доплат""")
    private val stripBudget = Regex("""(?:снять|сними|убрать|убери)\s+(?:лимит|ограничени|потолок)|без ограничени\p{L}* (?:по )?(?:взнос|бюджет)|(?:ограничени\p{L}*|лимит\p{L}*) (?:по |на )?(?:взнос|бюджет)\p{L}* (?:больше )?нет""")
    private val zeroBudget = Regex("""без (?:взноса|своих)|свои (?:средства )?не (?:вкладыва|вношу)""")
    private val whole = Regex("""(?:весь|полный|исходный) (?:заказ|комплект)|все позиции""")
    private val preserve = Regex("""нуж\p{L}*|обязател\p{L}*|остав\p{L}*|сохран\p{L}*|критич\p{L}*""")
    private val omit = Regex("""отлож\p{L}*|позже|потом|не нуж\p{L}*|исключ\p{L}*|убра\p{L}*|убери""")
    private val flexible = Regex("""не\s*обязател\p{L}*|(?:можно|допустимо)\s+(?:пока\s+)?(?:отлож\p{L}*|убра\p{L}*|исключ\p{L}*|позже|потом)""")
    private val indispensable = Regex("""нельзя|невозмож|не (?:работ|запуст|запуска|смог|смож|обой)""")
    private val keepItem = Regex("""не (?:убира|откладыва|исключа)""")
    private val tokens = Regex("""[а-яa-z]{4,}""")
    private val reset = Regex("""сброс\p{L}* (?:все )?(?:услов|приоритет)""")
    private val questionStart = Regex("""(?<!\p{L})(?:сколько|каков\p{L}*|как(?:ая|ие|ой|ую)?|почему|что если|(?:можно|нуж\p{L}*|хватит|получится|придется|придётся) ли)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val clauses = Regex("""[,;.:](?!\d)|\s+(?:но|а)\s+""", RegexOption.IGNORE_CASE)
    private val and = Regex("""\s+и\s+""", RegexOption.IGNORE_CASE)
    private val sentences = Regex("""(?<=[.!?])\s+|\n+""")
    private val unitPeriod = Regex("""(?<!\p{L})(тыс|млн|руб)\.""", RegexOption.IGNORE_CASE)

    private fun norm(value: String) = value.lowercase(Locale.ROOT).replace('ё', 'е')

    /** Preserve a statement preceding a follow-up question, ignoring the question and its dependent clauses. */
    private fun statements(text: String): List<String> = unitPeriod.replace(text, "$1").split(sentences).flatMap { part ->
        val sentence = part.trim()
        val start = questionStart.find(sentence)?.range?.first
        val statement = when {
            start != null -> sentence.substring(0, start)
            sentence.endsWith('?') -> ""
            else -> sentence
        }
        statement.split(clauses).flatMap(::coordinated).map { it.trim().trimEnd('!') }.filter { it.isNotBlank() }
    }

    /** Keep a common verb with its list of products, but separate independent wishes or amounts. */
    private fun coordinated(text: String): List<String> {
        val parts = text.split(and)
        if (parts.size < 2) return parts
        val clauses = mutableListOf(parts.first())
        for (next in parts.drop(1)) {
            val left = norm(clauses.last())
            val right = norm(next)
            val financial = ownFunds.containsMatchIn(left) || ownFunds.containsMatchIn(right) ||
                money.containsMatchIn(left) || money.containsMatchIn(right)
            if (financial || hasAction(left) && hasAction(right)) clauses.add(next)
            else clauses[clauses.lastIndex] += " и $next"
        }
        return clauses
    }

    private fun hasAction(text: String) = preserve.containsMatchIn(text) || omit.containsMatchIn(text) ||
        flexible.containsMatchIn(text) || keepItem.containsMatchIn(text) || text.startsWith("без ") ||
        unitCount.containsMatchIn(numberWord.replace(text) { words.getValue(it.value) })

    private enum class ItemChoice { KEEP, OMIT, FLEXIBLE }

    private fun choice(item: OrderLine, clause: String): ItemChoice? {
        val position = mention(item, clause) ?: return null
        val without = Regex("""без\s+(?:[а-я-]+\s+){0,2}$""").containsMatchIn(clause.take(position))
        return when {
            keepItem.containsMatchIn(clause) || without && indispensable.containsMatchIn(clause) -> ItemChoice.KEEP
            flexible.containsMatchIn(clause) -> ItemChoice.FLEXIBLE
            without || omit.containsMatchIn(clause) -> ItemChoice.OMIT
            preserve.containsMatchIn(clause) || quantity(clause, item) != null -> ItemChoice.KEEP
            else -> null
        }
    }

    fun read(previous: PurchasePriorities, input: String, items: List<OrderLine>, planned: BigDecimal): PurchasePriorities {
        var result = previous
        val catalogue = items.distinctBy { it.sku }
        for (statement in statements(input)) {
            val clause = norm(statement)
            if (reset.containsMatchIn(clause)) result = PurchasePriorities()
            if (stripBudget.containsMatchIn(clause)) result = result.copy(maxOwnRub = null)
            ownLimit(clause, planned)?.let { result = result.copy(maxOwnRub = it) }
            if (whole.containsMatchIn(clause)) result = result.copy(keepFull = !omit.containsMatchIn(clause))
            for (item in catalogue) {
                val sku = item.sku
                result = when (choice(item, clause)) {
                    ItemChoice.KEEP -> {
                        val range = quantity(clause, item, catalogue) ?: (
                            (result.required[sku] ?: 1)..(result.maxQuantities[sku]?.takeIf { it > 0 } ?: Int.MAX_VALUE)
                        )
                        result.copy(
                            required = if (range.first > 0) result.required + (sku to range.first) else result.required - sku,
                            maxQuantities = if (range.last < Int.MAX_VALUE) result.maxQuantities + (sku to range.last) else result.maxQuantities - sku,
                            omitted = result.omitted - sku,
                        )
                    }
                    ItemChoice.OMIT -> result.copy(required = result.required - sku, omitted = result.omitted + sku,
                        maxQuantities = result.maxQuantities - sku, keepFull = false)
                    ItemChoice.FLEXIBLE -> result.copy(required = result.required - sku, omitted = result.omitted - sku,
                        maxQuantities = result.maxQuantities - sku, keepFull = false)
                    null -> result
                }
            }
        }
        return result
    }

    /** Only unresolved product wishes go to the model. A price question or a contribution cannot imply a required SKU. */
    fun semanticWishes(input: String, items: List<OrderLine>): String = productStatements(input)
        .filter { statement -> items.none { choice(it, norm(statement)) != null } }.joinToString(". ")

    fun previousWishes(input: String): String = productStatements(input).joinToString(". ")

    private val reference = Regex("""(?<!\p{L})(?:его|ее|их|н[еи]х|н[её]е|н[её]й|него|нему|ним|она|оно|они|эт(?:у|от|а|и)|тот же|ту же|то же|прежн\p{L}*)(?!\p{L})""")
    fun referencesEarlier(input: String): Boolean = reference.containsMatchIn(norm(input))

    private fun productStatements(input: String) = statements(input).filter { statement ->
        val clause = norm(statement)
        (tokens.findAll(clause).take(2).count() >= 2 || referencesEarlier(clause)) && !ownFunds.containsMatchIn(clause) &&
            !money.containsMatchIn(clause) && !stripBudget.containsMatchIn(clause) &&
            !reset.containsMatchIn(clause) && !whole.containsMatchIn(clause)
    }

    fun hasExplicitChoice(input: String, item: OrderLine) = statements(input).any { choice(item, norm(it)) != null }

    private val unitCount = Regex("""(?<!\p{L})(?:(ровно|только|максимум|до|не больше|не более|минимум|хотя бы|не меньше|не менее)\s+)?(\d+)\s+(шт|единиц|стан|модул)\p{L}*""")
    private fun quantity(clause: String, item: OrderLine, catalogue: List<OrderLine> = listOf(item)): IntRange? {
        val normalized = numberWord.replace(clause) { words.getValue(it.value) }
        val count = unitCount.find(normalized)
            ?: return if (Regex("""(?<!\p{L})(оба|обе)(?!\p{L})""").containsMatchIn(clause)) 2..Int.MAX_VALUE else null
        val unit = count.groupValues[3]
        val named = catalogue.filter { mention(it, clause) != null }
        val subjects = if (unit == "модул" || unit == "стан") named.filter { unit in norm(it.name) } else named
        if (subjects.singleOrNull()?.sku != item.sku) return null
        val amount = count.groupValues[2].toIntOrNull() ?: return null
        return when (count.groupValues[1]) {
            "ровно", "только" -> amount..amount
            "максимум", "до", "не больше", "не более" -> 0..amount
            else -> if (amount == 0) 0..0 else amount..Int.MAX_VALUE
        }
    }

    private fun mention(item: OrderLine, clause: String): Int? {
        val name = norm(item.name)
        val aliases = tokens.findAll(name).map { it.value.take(5) }.toMutableSet()
        if ("подач" in name) aliases += listOf("автоподач", "подач")
        if ("станок" in name) aliases += listOf("станок", "станк")
        return aliases.mapNotNull { clause.indexOf(it).takeIf { offset -> offset >= 0 } }.minOrNull()
    }

    private fun ownLimit(clause: String, planned: BigDecimal): BigDecimal? {
        if (zeroBudget.containsMatchIn(clause)) return BigDecimal.ZERO
        if (!ownFunds.containsMatchIn(clause)) return null
        val numeric = numberWord.replace(clause) { words.getValue(it.value) }
        val match = money.findAll(numeric).singleOrNull() ?: return null
        val amount = match.groupValues[1].filterNot { it.isWhitespace() }.replace(',', '.').toBigDecimal()
        val multiplier = when (match.groupValues[2].take(2)) { "мл", "ми" -> 1_000_000; "ты" -> 1000; else -> 1 }
        val limit = amount.multiply(multiplier.toBigDecimal())
        val prefix = numeric.take(match.range.first)
        return if ("доплат" in prefix && "всего" !in prefix) planned + limit else limit
    }
}
