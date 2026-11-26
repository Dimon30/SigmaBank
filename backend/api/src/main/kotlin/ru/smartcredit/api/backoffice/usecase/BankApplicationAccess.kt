package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

/** Загрузка заявки для команд банка; ограничения переходов проверяет соответствующая команда. */
@Component
internal class BankApplicationAccess(private val applications: ApplicationRepository) {
    fun load(id: UUID): Application = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")
}
