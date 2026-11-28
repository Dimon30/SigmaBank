package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

@Component
class DossierReadAccess(private val applications: ApplicationRepository) {
    fun load(id: UUID): Application = applications.findById(id)?.takeIf { it.status != ApplicationStatus.DRAFT && it.submittedAt != null }
        ?: throw NotFoundException("Заявка не найдена")
}
