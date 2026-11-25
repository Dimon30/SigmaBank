package ru.smartcredit.api.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.BadCredentialsException
import tools.jackson.databind.json.JsonMapper

class ApiSecurityErrorsTest {
    @Test
    fun `фильтры возвращают 401 и 403 в одном формате без внутренних подробностей`() {
        val errors = ApiSecurityErrors()
        val unauthorized = MockHttpServletResponse()
        errors.commence(MockHttpServletRequest(), unauthorized, BadCredentialsException("internal secret details"))
        val forbidden = MockHttpServletResponse()
        errors.handle(MockHttpServletRequest(), forbidden, AccessDeniedException("internal secret details"))
        val mapper = JsonMapper.builder().build()
        for ((response, status, code) in listOf(Triple(unauthorized, 401, "UNAUTHORIZED"), Triple(forbidden, 403, "FORBIDDEN"))) {
            assertThat(response.status).isEqualTo(status)
            assertThat(response.contentType).startsWith("application/json")
            assertThat(response.characterEncoding).isEqualTo("UTF-8")
            assertThat(mapper.readTree(response.contentAsString).get("code").asString()).isEqualTo(code)
            assertThat(response.contentAsString).doesNotContain("internal secret details")
        }
    }
}
