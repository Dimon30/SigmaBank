package ru.smartcredit.api.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource

class ClientStagesTest {
    @ParameterizedTest
    @CsvSource(
        "DRAFT, DRAFT, 0, false",
        "SUBMITTED, CHECKING, 1, false",
        "CHECKING, CHECKING, 1, false",
        "ENRICHMENT, ASSESSMENT, 2, false",
        "SCORING, ASSESSMENT, 2, false",
        "MANUAL_REVIEW, MANUAL_REVIEW, 2, false",
        "INFO_REQUESTED, INFO_REQUESTED, 1, false",
        "APPROVED, DECISION, 3, false",
        "COUNTER_OFFER, DECISION, 3, false",
        "REJECTED, REJECTED, 3, true",
        "OFFER_ACCEPTED, SIGNING, 4, false",
        "SIGNED, DISBURSEMENT, 5, false",
        "ISSUED, ISSUED, 6, false",
        "DECLINED, CLOSED, 3, true",
        "CANCELLED, CLOSED, 0, true",
    )
    fun `статус сохраняет клиентский этап и пройденные шаги`(
        status: ApplicationStatus, code: String, current: Int, failed: Boolean,
    ) {
        assertThat(ClientStages.of(status).code).isEqualTo(code)
        val steps = ClientStages.progress(status, wasSubmitted = false)
        assertThat(steps.map { it.key }).containsExactly(
            "application", "checking", "assessment", "decision", "signing", "disbursement",
        )
        assertThat(steps.take(current).map { it.state }).containsExactlyElementsOf(List(current) { StepState.DONE })
        if (current < steps.size) {
            assertThat(steps[current].state).isEqualTo(if (failed) StepState.FAILED else StepState.CURRENT)
            assertThat(steps.drop(current + 1).map { it.state })
                .containsExactlyElementsOf(List(steps.size - current - 1) { StepState.PENDING })
        }
    }

    @ParameterizedTest
    @EnumSource(ApplicationStatus::class)
    fun `факт отправки влияет только на отозванную заявку`(status: ApplicationStatus) {
        val submitted = ClientStages.progress(status, wasSubmitted = true)
        if (status == ApplicationStatus.CANCELLED) {
            assertThat(submitted.map { it.state }).containsExactly(
                StepState.DONE, StepState.FAILED, StepState.PENDING,
                StepState.PENDING, StepState.PENDING, StepState.PENDING,
            )
        } else {
            assertThat(submitted).isEqualTo(ClientStages.progress(status, wasSubmitted = false))
        }
    }
}
