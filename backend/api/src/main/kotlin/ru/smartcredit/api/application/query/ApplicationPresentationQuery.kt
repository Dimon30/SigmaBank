package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ClientStage
import ru.smartcredit.api.application.ClientStages
import ru.smartcredit.api.application.ProgressStep
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.common.Jsonb
import tools.jackson.databind.JsonNode

data class ApplicationPresentation(
    val stage: ClientStage,
    val progress: List<ProgressStep>,
    val form: JsonNode,
    val canEdit: Boolean,
    val canCancel: Boolean,
)

/** Клиентское представление состояния и формы одного снимка заявки, без чтения других модулей. */
@Component
class ApplicationPresentationQuery(private val json: Jsonb) {
    fun read(app: Application): ApplicationPresentation = ApplicationPresentation(
        stage = ClientStages.of(app.status),
        progress = ClientStages.progress(app.status, app.submittedAt != null),
        form = json.tree(app.form),
        canEdit = app.status == ApplicationStatus.DRAFT,
        canCancel = Transitions.allowed(app.status, ApplicationStatus.CANCELLED, ActorType.CLIENT),
    )
}
