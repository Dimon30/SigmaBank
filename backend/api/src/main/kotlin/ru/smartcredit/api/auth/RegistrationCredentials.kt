package ru.smartcredit.api.auth

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.FieldProblem

@Service
internal class RegistrationCredentials(private val users: UserRepository) {
    fun check(login: String, email: String) {
        if (users.findByLogin(login) != null) {
            throw ConflictException("LOGIN_TAKEN", "Логин занят — придумайте другой", listOf(FieldProblem("login", "Логин занят")))
        }
        if (users.findByEmail(email) != null) {
            throw ConflictException("EMAIL_TAKEN", "Этот email уже используется", listOf(FieldProblem("email", "Email уже используется")))
        }

    }
}
