package ru.smartcredit.api.feed

import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved

/** Все заданные условия должны совпасть; причины идут в стабильном порядке. */
internal object FeedTargetingPolicy {
    /** null — материал не подходит клиенту; иначе — человекочитаемые причины, почему подходит. */
    @Suppress("UNCHECKED_CAST")
    fun match(targeting: Map<String, Any?>, ctx: FeedContext): List<String>? {
        val t = targeting
        val why = mutableListOf<String>()
        (t["kinds"] as? List<String>)?.let {
            if (ctx.kind.name !in it) return null
            why += if (ctx.kind == EntityKind.IP) "Для индивидуальных предпринимателей" else "Для юрлиц"
        }
        (t["sections"] as? List<String>)?.let {
            val section = ctx.section?.toString() ?: return null
            if (section !in it) return null
            why += "Для вашей отрасли: ${Okved.SECTIONS[ctx.section]?.lowercase()} (ОКВЭД ${ctx.okved})"
        }
        (t["stages"] as? List<String>)?.let {
            val hit = ctx.stages.firstOrNull { s -> s in it } ?: return null
            why += "По статусу вашей заявки: ${FeedSegments.STAGE_TITLES[hit] ?: hit}"
        }
        (t["smb"] as? List<String>)?.let {
            if (ctx.smb == null || ctx.smb !in it) return null
            why += "Для категории: ${FeedSegments.SMB_TITLES[ctx.smb]?.lowercase()}"
        }
        (t["bankClient"] as? Boolean)?.let {
            if (ctx.bankClient != it) return null
            why += "Вы клиент банка"
        }
        return why
    }

}
