package ru.smartcredit.api.backoffice.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.QueueGroup

@RestController
@RequestMapping("/api/v1/bank/applications")
@Tag(name = "bank-applications", description = "Рабочее место: очередь заявок, досье клиента, решения специалиста")
class BankQueueController(private val queries: ru.smartcredit.api.backoffice.query.BankQueueQueryService) {

    @GetMapping
    @Operation(operationId = "queue", summary = "Очередь заявок: группы, поиск по номеру, компании или ИНН, «мои»")
    fun queue(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) group: QueueGroup?,
        @RequestParam(required = false, defaultValue = "false") mine: Boolean,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "100") size: Int,
    ) = queries.queue(group, mine, q, CurrentUser.from(jwt),page,size)
}
