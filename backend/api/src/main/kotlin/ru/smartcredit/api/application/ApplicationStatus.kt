package ru.smartcredit.api.application

import ru.smartcredit.api.application.ApplicationStatus.APPROVED
import ru.smartcredit.api.application.ApplicationStatus.CANCELLED
import ru.smartcredit.api.application.ApplicationStatus.CHECKING
import ru.smartcredit.api.application.ApplicationStatus.COUNTER_OFFER
import ru.smartcredit.api.application.ApplicationStatus.DECLINED
import ru.smartcredit.api.application.ApplicationStatus.DRAFT
import ru.smartcredit.api.application.ApplicationStatus.ENRICHMENT
import ru.smartcredit.api.application.ApplicationStatus.INFO_REQUESTED
import ru.smartcredit.api.application.ApplicationStatus.ISSUED
import ru.smartcredit.api.application.ApplicationStatus.MANUAL_REVIEW
import ru.smartcredit.api.application.ApplicationStatus.OFFER_ACCEPTED
import ru.smartcredit.api.application.ApplicationStatus.REJECTED
import ru.smartcredit.api.application.ApplicationStatus.SCORING
import ru.smartcredit.api.application.ApplicationStatus.SIGNED
import ru.smartcredit.api.application.ApplicationStatus.SUBMITTED
import ru.smartcredit.api.common.ConflictException

enum class ActorType { CLIENT, EMPLOYEE, SYSTEM }

enum class ApplicationStatus(val title: String, val terminal: Boolean = false) {
    DRAFT("Черновик"),
    SUBMITTED("Отправлена"),
    CHECKING("Проверка данных"),
    ENRICHMENT("Запрос сведений из источников"),
    SCORING("Оценка заявки"),
    MANUAL_REVIEW("Рассмотрение специалистом"),
    INFO_REQUESTED("Нужны данные от клиента"),
    APPROVED("Одобрена"),
    COUNTER_OFFER("Одобрена на других условиях"),
    REJECTED("Отказ", terminal = true),
    OFFER_ACCEPTED("Предложение принято"),
    SIGNED("Договор подписан"),
    ISSUED("Кредит выдан", terminal = true),
    DECLINED("Клиент отказался от предложения", terminal = true),
    CANCELLED("Отозвана", terminal = true),
}

/**
 * Таблица разрешённых переходов (docs/state-machine.md) и кто может их выполнять.
 * Любой переход вне таблицы отклоняется с кодом INVALID_TRANSITION.
 */
object Transitions {
    private val CLIENT = setOf(ActorType.CLIENT)
    private val SYSTEM = setOf(ActorType.SYSTEM)
    private val EMPLOYEE = setOf(ActorType.EMPLOYEE)

    private val rules: Map<Pair<ApplicationStatus, ApplicationStatus>, Set<ActorType>> = buildMap {
        put(DRAFT to SUBMITTED, CLIENT)
        put(DRAFT to CANCELLED, CLIENT)
        put(SUBMITTED to CHECKING, SYSTEM)
        put(SUBMITTED to CANCELLED, CLIENT)
        put(CHECKING to ENRICHMENT, SYSTEM)
        put(CHECKING to INFO_REQUESTED, SYSTEM)
        put(CHECKING to CANCELLED, CLIENT)
        put(ENRICHMENT to SCORING, SYSTEM)
        put(ENRICHMENT to MANUAL_REVIEW, SYSTEM)
        listOf(APPROVED, COUNTER_OFFER, REJECTED, INFO_REQUESTED, MANUAL_REVIEW).forEach { put(SCORING to it, SYSTEM) }
        listOf(APPROVED, COUNTER_OFFER, REJECTED, INFO_REQUESTED).forEach { put(MANUAL_REVIEW to it, EMPLOYEE) }
        put(INFO_REQUESTED to CHECKING, CLIENT)
        put(INFO_REQUESTED to CANCELLED, CLIENT)
        listOf(APPROVED, COUNTER_OFFER).forEach {
            put(it to OFFER_ACCEPTED, CLIENT)
            put(it to DECLINED, CLIENT)
        }
        put(OFFER_ACCEPTED to SIGNED, CLIENT)
        put(SIGNED to ISSUED, SYSTEM)
    }

    fun allowed(from: ApplicationStatus, to: ApplicationStatus, actor: ActorType): Boolean =
        rules[from to to]?.contains(actor) == true

    fun targets(from: ApplicationStatus): Set<ApplicationStatus> =
        rules.keys.filter { it.first == from }.map { it.second }.toSet()

    fun all(): Map<Pair<ApplicationStatus, ApplicationStatus>, Set<ActorType>> = rules

    fun check(from: ApplicationStatus, to: ApplicationStatus, actor: ActorType) {
        if (!allowed(from, to, actor)) {
            throw ConflictException(
                "INVALID_TRANSITION",
                "Нельзя перевести заявку из статуса «${from.title}» в «${to.title}»",
                mapOf("from" to from, "to" to to, "actor" to actor),
            )
        }
    }
}

/** Как статус выглядит для клиента: простыми словами и с понятным следующим шагом. */
data class ClientStage(
    val code: String,
    val title: String,
    val description: String,
    val actionRequired: Boolean,
    val nextStep: String?,
)

enum class StepState { DONE, CURRENT, PENDING, FAILED }

data class ProgressStep(val key: String, val title: String, val state: StepState)

object ClientStages {
    fun of(status: ApplicationStatus): ClientStage = when (status) {
        DRAFT -> ClientStage("DRAFT", "Черновик", "Заявка ещё не отправлена. Данные сохраняются автоматически.", true,
            "Заполните заявку и отправьте её в банк")
        SUBMITTED, CHECKING -> ClientStage("CHECKING", "Проверяем данные",
            "Проверяем, что заявка заполнена полностью и без ошибок.", false, "Ничего делать не нужно — мы сообщим о результате")
        ENRICHMENT, SCORING -> ClientStage("ASSESSMENT", "Оцениваем заявку",
            "Запрашиваем сведения из реестров и бюро кредитных историй и оцениваем заявку.", false,
            "Ничего делать не нужно — обычно это занимает несколько минут")
        MANUAL_REVIEW -> ClientStage("MANUAL_REVIEW", "Заявку рассматривает специалист",
            "Кредитный аналитик изучает заявку, чтобы предложить лучшие условия.", false,
            "Ничего делать не нужно — если понадобятся данные, мы напишем здесь")
        INFO_REQUESTED -> ClientStage("INFO_REQUESTED", "Нужны данные",
            "Банку нужно уточнить информацию, чтобы продолжить рассмотрение.", true,
            "Ответьте на вопрос банка или загрузите документы")
        APPROVED -> ClientStage("DECISION", "Решение готово: одобрено",
            "Банк готов выдать кредит на запрошенных условиях.", true, "Ознакомьтесь с предложением и примите его")
        COUNTER_OFFER -> ClientStage("DECISION", "Решение готово: есть предложение",
            "Банк готов выдать кредит на других условиях.", true, "Сравните условия и примите предложение или откажитесь")
        REJECTED -> ClientStage("REJECTED", "Отказ",
            "Сейчас банк не может выдать кредит на этих условиях.", false, "Причины и альтернативы — в ленте")
        OFFER_ACCEPTED -> ClientStage("SIGNING", "Подпишите договор",
            "Предложение принято. Осталось подписать договор.", true, "Подтвердите подписание паролем от кабинета")
        SIGNED -> ClientStage("DISBURSEMENT", "Выдаём кредит",
            "Договор подписан, деньги поступят на расчётный счёт.", false, "Ничего делать не нужно")
        ISSUED -> ClientStage("ISSUED", "Кредит выдан", "Деньги на расчётном счёте.", false, "График платежей — в заявке")
        DECLINED -> ClientStage("CLOSED", "Вы отказались от предложения", "Заявка закрыта.", false, "Можно подать новую заявку")
        CANCELLED -> ClientStage("CLOSED", "Заявка отозвана", "Заявка закрыта.", false, "Можно подать новую заявку")
    }

    private val STEPS = listOf(
        "application" to "Заявка",
        "checking" to "Проверка данных",
        "assessment" to "Оценка",
        "decision" to "Решение",
        "signing" to "Подписание",
        "disbursement" to "Выдача",
    )

    fun progress(status: ApplicationStatus, wasSubmitted: Boolean): List<ProgressStep> {
        val (current, failed) = when (status) {
            DRAFT -> 0 to false
            SUBMITTED, CHECKING, INFO_REQUESTED -> 1 to false
            ENRICHMENT, SCORING, MANUAL_REVIEW -> 2 to false
            APPROVED, COUNTER_OFFER -> 3 to false
            REJECTED, DECLINED -> 3 to true
            OFFER_ACCEPTED -> 4 to false
            SIGNED -> 5 to false
            ISSUED -> STEPS.size to false
            CANCELLED -> (if (wasSubmitted) 1 else 0) to true
        }
        return STEPS.mapIndexed { i, (key, title) ->
            val state = when {
                i < current -> StepState.DONE
                i == current && failed -> StepState.FAILED
                i == current -> StepState.CURRENT
                else -> StepState.PENDING
            }
            ProgressStep(key, title, state)
        }
    }
}
