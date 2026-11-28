package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

class AuthAndCompanyTest : ApiTest() {

    @Test
    fun `демо-панель показывает шесть клиентов, внешнего и внутреннего агентов и двух сотрудников кредитования`() {
        mvc.get("/api/v1/auth/demo-accounts").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(10) }
            jsonPath("$[0].login") { value("demo-coffee") }
            jsonPath("$[6].role") { value("SALES_AGENT") }
            jsonPath("$[6].login") { value("demo-agent") }
            jsonPath("$[7].role") { value("SALES_AGENT") }
            jsonPath("$[7].login") { value("demo-agent-internal") }
            jsonPath("$[8].role") { value("UNDERWRITER") }
            jsonPath("$[9].role") { value("HEAD") }
            jsonPath("$[0].scenario") { exists() }
        }
    }

    @Test
    fun `вход по паролю и профиль пользователя`() {
        val body = mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"demo-metal","password":"demo1234"}"""
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        val token = apiJson(body).get("accessToken").asString()

        mvc.get("/api/v1/auth/me") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.role") { value("CLIENT") }
            jsonPath("$.companyName") { exists() }
        }
    }

    @Test
    fun `неверный пароль отклоняется`() {
        mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"demo-metal","password":"wrong"}"""
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("BAD_CREDENTIALS") }
        }
    }

    @Test
    fun `сведения о компании подтягиваются из реестра в формате ФНС`() {
        val token = tokenFor("demo-metal")
        mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.inn") { value("0199100220") }
            jsonPath("$.kind") { value("UL") }
            jsonPath("$.mainActivity.code") { value("25.62") }
            jsonPath("$.mainActivity.section") { value("C") }
            jsonPath("$.source.register") { value("ЕГРЮЛ") }
            jsonPath("$.source.format") { value("Формат сведений ЕГРЮЛ 4.07 (ФНС России)") }
        }
    }

    @Test
    fun `сотрудник банка не может открыть раздел клиента`() {
        val token = tokenFor("analyst")
        mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }.andExpect {
            status { isForbidden() }
        }
    }
}
