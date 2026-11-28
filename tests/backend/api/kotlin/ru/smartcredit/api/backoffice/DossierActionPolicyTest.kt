package ru.smartcredit.api.backoffice

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import java.math.BigDecimal
import java.util.UUID

class DossierActionPolicyTest {
    private val policy = DossierActionPolicy()
    private val analyst = CurrentUser(UUID.randomUUID(), Role.UNDERWRITER, null, "Аналитик")

    @ParameterizedTest
    @EnumSource(ApplicationStatus::class)
    fun `действия доступны только на ручном рассмотрении`(status: ApplicationStatus) {
        val app = application(status, null)
        val actions = policy.actions(app, analyst)
        val inReview = status == ApplicationStatus.MANUAL_REVIEW
        assertThat(actions.canAssign).isEqualTo(inReview)
        assertThat(actions.canDecide).isFalse()
        assertThat(actions.canRequestInfo).isFalse()
        assertThat(actions.decisionLimit).isEqualByComparingTo(BigDecimal("30000000"))
    }

    @Test
    fun `своё назначение скрывает повторное взятие в работу но сохраняет решение и запрос`() {
        val actions = policy.actions(application(ApplicationStatus.MANUAL_REVIEW, analyst.id), analyst)
        assertThat(actions.canAssign).isFalse()
        assertThat(actions.canDecide).isTrue()
        assertThat(actions.canRequestInfo).isTrue()
        assertThat(policy.actions(application(ApplicationStatus.MANUAL_REVIEW, UUID.randomUUID()), analyst).canAssign).isTrue()
    }

    @Test
    fun `у руководителя нет лимита аналитика а доступность действий та же`() {
        val app = application(ApplicationStatus.MANUAL_REVIEW, null)
        val head = analyst.copy(role = Role.HEAD)
        assertThat(policy.actions(app, head)).isEqualTo(
            DossierActions(canAssign = true, canDecide = true, canRequestInfo = true, decisionLimit = null),
        )
    }

    private fun application(status: ApplicationStatus, assignee: UUID?): Application = mockk {
        every { this@mockk.status } returns status
        every { assigneeId } returns assignee
    }
}
