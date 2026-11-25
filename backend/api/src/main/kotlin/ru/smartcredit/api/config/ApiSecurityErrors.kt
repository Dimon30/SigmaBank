package ru.smartcredit.api.config

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.stereotype.Component

/** Единый безопасный JSON-ответ фильтров безопасности без внутренних причин исключения. */
@Component
class ApiSecurityErrors : AuthenticationEntryPoint, AccessDeniedHandler {
    override fun commence(request: HttpServletRequest, response: HttpServletResponse, exception: AuthenticationException) =
        response.writeError(HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED", "Требуется вход в систему")

    override fun handle(request: HttpServletRequest, response: HttpServletResponse, exception: AccessDeniedException) =
        response.writeError(HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "Недостаточно прав для этого действия")

    private fun HttpServletResponse.writeError(status: Int, code: String, message: String) {
        this.status = status
        contentType = MediaType.APPLICATION_JSON_VALUE
        characterEncoding = "UTF-8"
        writer.write("""{"code":"$code","message":"$message"}""")
    }
}
