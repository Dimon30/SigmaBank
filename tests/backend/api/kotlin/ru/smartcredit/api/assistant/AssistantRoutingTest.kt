package ru.smartcredit.api.assistant

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.config.AppProperties

class AssistantRoutingTest {
    private val local = mockk<LlmClient>()
    private val cloud = mockk<RouterAiClient>()
    private val parser = mockk<TaskReplyParser>()
    private val facts = DraftRequestEvidence.read("2 млн на 24 месяца")

    private fun service(provider: AppProperties.LlmProvider) =
        AssistantService(local, parser, AppProperties(llm = AppProperties.Llm(provider = provider)), cloud)

    @Test fun `local mode stays local even when the model is unavailable`() {
        every { local.chat(any(), any(), any(), any(), any()) } returns null
        assertThat(service(AppProperties.LlmProvider.OLLAMA).parseDraftEvidence(facts).source).isEqualTo(AnswerSource.TEMPLATE)
        verify(exactly = 0) { cloud.chat(any(), any(), any(), any(), any()) }
    }

    @Test fun `remote mode is scoped to client draft preparation and consults only the selected provider`() {
        val service = service(AppProperties.LlmProvider.ROUTERAI)
        every { local.chat(any(), any(), any(), any(), any()) } returns null
        every { cloud.chat(any(), any(), any(), any(), any()) } returns null

        service.parse("Свободный текст предпринимателя")
        verify(exactly = 0) { cloud.chat(any(), any(), any(), any(), any()) }
        service.parseDraftEvidence(facts)

        verify(exactly = 1) { local.chat(any(), any(), any(), any(), any()) }
        verify(exactly = 1) { cloud.chat(any(), facts.modelInput(), any(), any(), any()) }
    }
}
