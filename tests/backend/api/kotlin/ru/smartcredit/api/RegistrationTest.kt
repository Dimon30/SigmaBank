package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.auth.RegistrationPreparation
import ru.smartcredit.api.auth.RegistrationRequest
import ru.smartcredit.api.auth.RegistrationWriter
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.fns.TaxpayerId
import tools.jackson.databind.JsonNode
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RegistrationTest : ApiTest() {
    @Autowired private lateinit var preparation: RegistrationPreparation
    @Autowired private lateinit var writer: RegistrationWriter

    private fun body(inn: String, login: String, email: String, extra: String = "") = """
        {"inn":"$inn","lastName":"воронов","firstName":"Алексей","middleName":"Иванович","position":"Генеральный директор",
         "phone":"8 (912) 345-67-89","email":"$email","login":"$login","password":"Vorona2026",
         "personalDataConsent":true,"authorityConfirmed":true $extra}
    """.trimIndent()

    private fun register(json: String) = mvc.post("/api/v1/auth/register") {
        contentType = MediaType.APPLICATION_JSON
        content = json
    }

    private fun json(s: String): JsonNode = apiJson(s)

    @Test
    fun `две завершившиеся предварительные проверки ИНН создают одну учётную запись`() {
        val inn = TaxpayerId.completeCompany("770517879")
        val requests = listOf("first", "second").map { suffix ->
            val raw = body(inn, "race-$suffix", "race-$suffix@example.org")
            preparation.prepare(mapper.readValue(raw, RegistrationRequest::class.java))
        }
        val start = CyclicBarrier(requests.size)
        val pool = Executors.newFixedThreadPool(requests.size)
        try {
            val futures = requests.map { request -> pool.submit<String> {
                start.await(10, TimeUnit.SECONDS)
                try {
                    writer.create(request)
                    "CREATED"
                } catch (e: ConflictException) {
                    e.code
                }
            } }
            val results = futures.map { it.get(20, TimeUnit.SECONDS) }
            assertThat(results).containsExactlyInAnyOrder("CREATED", "COMPANY_ALREADY_REGISTERED")
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `регистрация — компания из ЕГРЮЛ, учётка, сразу вход в кабинет`() {
        val inn = TaxpayerId.completeCompany("770123456")
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect {
            status { isOk() }
            jsonPath("$.kind") { value("UL") }
            jsonPath("$.name") { value("ООО \"ТЕСТ\"") }
            jsonPath("$.active") { value(true) }
            jsonPath("$.alreadyRegistered") { value(false) }
            jsonPath("$.positions[0]") { value("Генеральный директор") }
        }

        val response = register(body(inn, "a.voronov", "a.voronov@example.com")).andExpect { status { isCreated() } }
            .andReturn().response.contentAsString
        val token = json(response).get("accessToken").asString()
        assertThat(json(response).get("user").get("fullName").asString()).isEqualTo("Воронов Алексей Иванович")

        mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.inn") { value(inn) }
            jsonPath("$.headName") { exists() }
        }
        // Повторно подключить ту же компанию нельзя — нужно войти
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect { jsonPath("$.alreadyRegistered") { value(true) } }
        register(body(inn, "a.voronov2", "other@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMPANY_ALREADY_REGISTERED") }
        }
        // Вход по логину и паролю из регистрации
        mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"A.Voronov","password":"Vorona2026"}"""
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `ошибки по каждому полю, ИНН с неверной контрольной суммой`() {
        val response = register("{}").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_ERROR") }
        }.andReturn().response.contentAsString
        val fields = json(response).get("details").let { d -> (0 until d.size()).map { d.get(it).get("field").asString() } }
        assertThat(fields).contains("inn", "lastName", "firstName", "position", "phone", "email", "login", "password",
            "personalDataConsent", "authorityConfirmed")

        val valid = TaxpayerId.completeCompany("770765432")
        val broken = valid.dropLast(1) + ((valid.last().digitToInt() + 1) % 10)
        mvc.get("/api/v1/auth/registration/company") { param("inn", broken) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("BAD_INN") }
        }
    }

    @Test
    fun `занятый логин и уже подключённая демо-компания`() {
        register(body(TaxpayerId.completeCompany("770222333"), "analyst", "new@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("LOGIN_TAKEN") }
        }
        register(body("0199100220", "metal.owner", "metal@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMPANY_ALREADY_REGISTERED") }
        }
    }

    @Test
    fun `мобильный номер приводится к виду +79XXXXXXXXX`() {
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("8 (912) 345-67-89")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 912 345 67 89")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("9123456789")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 495 123 45 67")).isNull()
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("12345")).isNull()
    }
}
