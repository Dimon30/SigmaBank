package ru.smartcredit.api.assistant

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@Tag(name = "assistant", description = "ИИ-помощник с шаблонными ответами, если модель недоступна")
class AssistantController(private val service: AssistantService) {
    @PostMapping("/api/v1/client/assistant/parse")
    @Operation(summary = "Разобрать задачу клиента, описанную своими словами: цель, сумма, срок")
    fun parse(@RequestBody request: ParseRequest) = service.parse(request.text)

}
