package ru.smartcredit.api.analytics

import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

data class ProductEventRequest(val type: String, val step: String? = null)

@RestController
@RequestMapping("/api/v1/client/analytics")
class ProductAnalyticsController(private val jdbc: JdbcClient) {
    private data class EventRule(val applicationRequired: Boolean, val steps: Set<String?> = setOf(null))
    private val rules = mapOf(
        "CREDIT_OPENED" to EventRule(false),
        "RECOMMENDATIONS_VIEWED" to EventRule(false),
        "DRAFT_OPENED" to EventRule(true),
        "FORM_VALIDATION_FAILED" to EventRule(true),
        "FORM_STEP_VIEWED" to EventRule(true, setOf("terms", "finance", "collateral", "review")),
        "OFFER_DECLINE_REASON" to EventRule(true, setOf("amount", "rate", "term", "no_need", "other")),
    )

    @PostMapping("/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun record(@AuthenticationPrincipal jwt: Jwt, @RequestBody event: ProductEventRequest) = insert(jwt, null, event)

    @PostMapping("/applications/{id}/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun recordForApplication(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody event: ProductEventRequest) = insert(jwt, id, event)

    private fun insert(jwt: Jwt, applicationId: UUID?, event: ProductEventRequest) {
        val user = CurrentUser.from(jwt)
        val companyId = user.requireCompany()
        val rule = rules[event.type]
        if (rule == null || rule.applicationRequired != (applicationId != null) || event.step !in rule.steps) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRODUCT_EVENT", "Недопустимое событие")
        }
        if (applicationId != null) {
            val owned = jdbc.sql("select count(*) from applications where id = :id and company_id = :company")
                .param("id", applicationId).param("company", companyId).query(Int::class.java).single()
            if (owned == 0) throw NotFoundException("Заявка не найдена")
            if (event.type == "OFFER_DECLINE_REASON") {
                val declined = jdbc.sql("select count(*) from applications where id = :id and status = 'DECLINED'")
                    .param("id", applicationId).query(Int::class.java).single()
                if (declined == 0) throw ApiException(HttpStatus.CONFLICT, "OFFER_NOT_DECLINED", "Предложение ещё не отклонено")
            }
        }
        jdbc.sql("insert into product_events(user_id, company_id, application_id, event_type, step) values (:user, :company, :application, :type, :step)")
            .param("user", user.id).param("company", companyId).param("application", applicationId)
            .param("type", event.type).param("step", event.step).update()
    }
}
