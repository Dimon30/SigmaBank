package ru.smartcredit.api.application

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

fun Application.isApplicant(user: CurrentUser): Boolean =
    user.role == Role.CLIENT && companyId == user.companyId && applicantId == user.id

/** Чтение заявки с общей для команд и представлений проверкой принадлежности компании. */
@Component
class ApplicationAccess(private val applications: ApplicationRepository, private val visibility: ClientApplicationVisibility) {
    fun load(user: CurrentUser, id: UUID): Application {
        val app = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")
        // Клиент видит только заявки своей компании; чужая заявка неотличима от несуществующей
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Заявка не найдена")
        if (user.role == Role.CLIENT) visibility.requireVisible(user, id)
        return app
    }
}
