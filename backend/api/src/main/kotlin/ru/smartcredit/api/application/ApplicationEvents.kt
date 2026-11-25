package ru.smartcredit.api.application

/** Типы событий жизненного цикла заявки. */
object EventTypes {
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
