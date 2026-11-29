package ru.smartcredit.api

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.assertj.core.api.Assertions.assertThat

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

    @Test
    fun `профиль компании сохраняется только для своей компании и переживает обновление реестра`() {
        val token = tokenFor("demo-metal")
        val otherToken = tokenFor("demo-coffee")
        val otherBefore = mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $otherToken") }
            .andReturn().response.contentAsString
        mvc.put("/api/v1/client/company") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"brand":"Мастерская металла","contactPhone":"+7 (495) 123-45-67",
                "contactEmail":" INFO@METAL.EXAMPLE ","website":"https://metal.example",
                "actualAddress":"Москва, ул. Производственная, 1","description":"Изготавливаем детали на заказ"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.displayName") { value("Мастерская металла") }
            jsonPath("$.contactEmail") { value("info@metal.example") }
            jsonPath("$.actualAddress") { value("Москва, ул. Производственная, 1") }
        }
        mvc.post("/api/v1/client/company/refresh") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.inn") { value("0199100220") }
            jsonPath("$.brand") { value("Мастерская металла") }
            jsonPath("$.contactPhone") { value("+7 (495) 123-45-67") }
            jsonPath("$.website") { value("https://metal.example") }
            jsonPath("$.description") { value("Изготавливаем детали на заказ") }
        }
        val otherAfter = mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $otherToken") }
            .andReturn().response.contentAsString
        assertThat(otherAfter).isEqualTo(otherBefore)
        mvc.put("/api/v1/client/company") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect {
            status { isOk() }
            jsonPath("$.brand") { doesNotExist() }
            jsonPath("$.website") { doesNotExist() }
            jsonPath("$.description") { doesNotExist() }
        }
    }

    @Test
    fun `ошибки контактов компании возвращаются по полям`() {
        mvc.put("/api/v1/client/company") {
            header("Authorization", "Bearer ${tokenFor("demo-metal")}")
            contentType = MediaType.APPLICATION_JSON
            content = """{"contactPhone":"abc","contactEmail":"invalid","website":"javascript:alert(1)"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_ERROR") }
            jsonPath("$.details[0].field") { value("contactPhone") }
            jsonPath("$.details[1].field") { value("contactEmail") }
            jsonPath("$.details[2].field") { value("website") }
        }
    }

    @Test
    fun `сотрудник банка не может редактировать компанию клиента`() {
        mvc.put("/api/v1/client/company") {
            header("Authorization", "Bearer ${tokenFor("analyst")}")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isForbidden() } }
    }

}
