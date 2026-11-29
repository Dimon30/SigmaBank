package ru.smartcredit.api.purchaseoptions.conversation

import ru.smartcredit.api.checkout.OrderLine
import java.math.BigDecimal
import java.util.Locale

/** Only explicit purchase constraints are carried over into the next turn. */
internal object PurchasePreferenceReader {
    private val money = Regex("""(?<![\d.,])(\d+(?:[ \u00a0]\d{3})*(?:[.,]\d{1,2})?)\s*(миллион\p{L}*|млн|тысяч\p{L}*|тыс|руб\p{L}*|₽)(?!\p{L})""")
    private val words = mapOf("ноль" to "0", "одного" to "1", "один" to "1", "двух" to "2", "два" to "2",
        "трех" to "3", "три" to "3", "четырех" to "4", "четыре" to "4", "пяти" to "5", "пять" to "5")
    private val stripBudget = Regex("""(?:снять|сними|убрать|убери)\s+(?:лимит|ограничение|потолок)|без ограничения (?:взноса|бюджета)""")
    private val preserve = Regex("""нуж\p{L}*|обязател\p{L}*|остав\p{L}*|сохран\p{L}*|критич\p{L}*|не (?:убира\p{L}*|откладыва\p{L}*)|не\s+(?:работ\p{L}*|запуст\p{L}*|запуска\p{L}*)|невозмож\p{L}*""")
    private val omit = Regex("""отлож\p{L}*|позже|потом|не нуж\p{L}*|исключ\p{L}*|убра\p{L}*|убери""")
    private val tokens = Regex("""[а-яa-z]{4,}""")

    fun read(previous: PurchasePriorities, input: String, items: List<OrderLine>, planned: BigDecimal): PurchasePriorities {
        val text = input.lowercase(Locale.ROOT).replace('ё', 'е')
        var result = if ("сброс" in text && ("услов" in text || "приоритет" in text)) PurchasePriorities() else previous
        val amount = ownLimit(text, planned)
        if (stripBudget.containsMatchIn(text)) result = result.copy(maxOwnRub = null)
        if (amount != null) result = result.copy(maxOwnRub = amount)
        if (Regex("""(?:весь|полный|исходный) (?:заказ|комплект)|все позиции""").containsMatchIn(text)) {
            result = result.copy(keepFull = !omit.containsMatchIn(text))
        }
        val excluded = result.omitted.toMutableSet()
        val required = result.required.toMutableMap()
        // Keep the polarity of each clause separate when a user names two positions.
        for (clause in text.split(Regex("""[.;!?]|,\s+|\s+но\s+|\s+а\s+"""))) {
            for (item in items.distinctBy { it.sku }) {
                val position = mention(item, clause) ?: continue
                val withoutItem = Regex("""без\s+(?:[а-я-]+\s+){0,2}$""").containsMatchIn(clause.take(position))
                val indispensable = withoutItem && Regex("""нельзя|не (?:работ|запуст|запуска)|невозмож""").containsMatchIn(clause.drop(position))
                val negatedOmission = indispensable || Regex("""не (?:убира|откладыва)""").containsMatchIn(clause)
                if ((withoutItem || omit.containsMatchIn(clause)) && !negatedOmission) {
                    excluded += item.sku
                    required.remove(item.sku)
                    result = result.copy(keepFull = false)
                } else if (preserve.containsMatchIn(clause) || negatedOmission) {
                    val number = Regex("""(?:^|\s)([1-5])\s+(?:шт|единиц|стан|модул)""").find(clause)?.groupValues?.get(1)?.toInt()
                    required[item.sku] = number ?: if (Regex("""(?<!\p{L})(оба|обе|два|две)(?!\p{L})""").containsMatchIn(clause)) 2 else 1
                    excluded.remove(item.sku)
                }
            }
        }
        return result.copy(required = required, omitted = excluded)
    }

    private fun mention(item: OrderLine, clause: String): Int? {
        val name = item.name.lowercase(Locale.ROOT)
        val aliases = tokens.findAll(name).map { it.value.take(5) }.toMutableSet()
        // Common alternative forms of Russian catalogue terms.
        if ("подач" in name) aliases += listOf("автоподач", "подач")
        if ("станок" in name) aliases += listOf("станок", "станк")
        return aliases.mapNotNull { clause.indexOf(it).takeIf { offset -> offset >= 0 } }.minOrNull()
    }

    private fun ownLimit(text: String, planned: BigDecimal): BigDecimal? {
        if (Regex("""без (?:взноса|своих)|свои (?:средства )?не (?:вкладыва|вношу)""").containsMatchIn(text)) return BigDecimal.ZERO
        val numeric = text.replace(Regex("""(?<!\p{L})(${words.keys.joinToString("|")})(?!\p{L})""")) { words.getValue(it.value) }
        val clauses = numeric.split(Regex("""[;!?]|,(?!\d)|\s+но\s+|\s+а\s+"""))
        for (clause in clauses) for (match in money.findAll(clause)) {
            val left = clause.take(match.range.first).takeLast(65)
            val right = clause.drop(match.range.last + 1).take(40)
            val context = (left + " " + right).replace(Regex("""\s+"""), " ")
            val own = Regex("""своих|своими|собственн|свои |взнос|бюджет|влож|внес|внести|выдел|доплат""").containsMatchIn(context)
            if (!own) continue
            val value = match.groupValues[1].replace(" ", "").replace("\u00a0", "").replace(',', '.').toBigDecimalOrNull() ?: continue
            val multiplier = when (match.groupValues[2].take(2)) { "мл", "ми" -> 1_000_000; "ты" -> 1000; else -> 1 }
            val limit = value.multiply(multiplier.toBigDecimal())
            return if ("доплат" in left && "всего" !in left) planned + limit else limit
        }
        return null
    }
}
