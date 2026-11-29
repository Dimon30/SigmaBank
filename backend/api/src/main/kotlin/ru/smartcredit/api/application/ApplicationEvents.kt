package ru.smartcredit.api.application

/** Типы событий жизненного цикла заявки. */
object EventTypes {
    const val IN_PERSON_DRAFT_ACCEPTED = "IN_PERSON_DRAFT_ACCEPTED"
    const val REFERRAL_ACCEPTED = "REFERRAL_ACCEPTED"
    const val SALES_AGENT_GRANTED = "SALES_AGENT_GRANTED"
    const val SALES_AGENT_REVOKED = "SALES_AGENT_REVOKED"
    const val SALES_DRAFT_UPDATED = "SALES_DRAFT_UPDATED"
    const val SALES_DRAFT_HANDED_OFF = "SALES_DRAFT_HANDED_OFF"
    const val SALES_DRAFT_RETURNED = "SALES_DRAFT_RETURNED"

    val salesTitles = mapOf(
        IN_PERSON_DRAFT_ACCEPTED to "Клиент принял очный черновик агента",
        REFERRAL_ACCEPTED to "Заявка начата по приглашению агента",
        SALES_AGENT_GRANTED to "Клиент предоставил агенту доступ к заявке",
        SALES_AGENT_REVOKED to "Клиент отозвал доступ агента",
        SALES_DRAFT_UPDATED to "Агент обновил условия черновика",
        SALES_DRAFT_HANDED_OFF to "Агент передал черновик клиенту на проверку",
        SALES_DRAFT_RETURNED to "Клиент вернул черновик на доработку",
    )

    const val DRAFT_CREATED = "DRAFT_CREATED"
    const val SUBMITTED = "SUBMITTED"
    const val CANCELLED = "CANCELLED"
    const val STATUS_CHANGED = "STATUS_CHANGED"
    const val SOURCES_COLLECTED = "SOURCES_COLLECTED"
    const val SOURCE_RETRY = "SOURCE_RETRY"
    const val SCORING_COMPLETED = "SCORING_COMPLETED"
    const val INFO_PROVIDED = "INFO_PROVIDED"
    const val OFFER_ACCEPTED = "OFFER_ACCEPTED"
    const val OFFER_DECLINED = "OFFER_DECLINED"
    const val CONTRACT_SIGNED = "CONTRACT_SIGNED"
    const val ASSIGNED = "ASSIGNED"
    const val DOCUMENT_UPLOADED = "DOCUMENT_UPLOADED"
    const val DOCUMENT_REMOVED = "DOCUMENT_REMOVED"
}
