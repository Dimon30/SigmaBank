package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.fns.TaxpayerId
import tools.jackson.databind.JsonNode
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RegistrationTest : ApiTest() {
    @Autowired private lateinit var users: UserRepository

    private fun body(inn: String, login: String, email: String, position: String = "Генеральный директор") = """
        {"inn":"$inn","lastName":"воронов","firstName":"Алексей","middleName":"Иванович","position":"$position",
         "phone":"8 (912) 345-67-89","email":"$email","login":"$login","password":"Vorona2026",
         "personalDataConsent":true,"authorityConfirmed":true}
    """.trimIndent()

    private fun json(s: String): JsonNode = apiJson(s)

    @Test
    fun `параллельное одобрение двух заявок на один ИНН создаёт одну учётную запись`() {
        val inn = TaxpayerId.completeCompany("019917879")
        val logins = listOf("race-first", "race-second")
        val ids = logins.map { login ->
            val response = mvc.submitRegistration(body(inn, login, "$login@example.org")).andExpect {
                status { isAccepted() }
                jsonPath("$.status") { value("PENDING") }
            }.andReturn().response
            assertThat(users.findByLogin(login)).isNull()
            json(response.contentAsString).get("id").asString()
        }
        val reviewer = tokenFor("analyst")
        val start = CyclicBarrier(ids.size)
        val pool = Executors.newFixedThreadPool(ids.size)
        try {
            val futures = ids.map { id ->
                pool.submit(Callable {
                    start.await(10, TimeUnit.SECONDS)
                    mvc.approveRegistration(id, reviewer).andReturn().response
                })
            }
            val responses = futures.map { it.get(20, TimeUnit.SECONDS) }
            assertThat(responses.map { it.status }).containsExactlyInAnyOrder(204, 409)
            val conflict = responses.single { it.status == 409 }
            assertThat(json(conflict.contentAsString).get("code").asString()).isEqualTo("COMPANY_ALREADY_REGISTERED")
            assertThat(logins.mapNotNull(users::findByLogin)).hasSize(1)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `регистрация компании из ЕГРЮЛ открывает кабинет после одобрения банком`() {
        val inn = TaxpayerId.completeCompany("019923456")
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect {
            status { isOk() }
            jsonPath("$.kind") { value("UL") }
            jsonPath("$.name") { value("ООО \"ТЕСТ\"") }
            jsonPath("$.active") { value(true) }
            jsonPath("$.alreadyRegistered") { value(false) }
            jsonPath("$.positions[0]") { value("Генеральный директор") }
        }

        val position = "Руководитель отдела закупок O'Brien"
        val submitted = mvc.submitRegistration(body(inn, "a.voronov", "a.voronov@example.com", position)).andExpect {
            status { isAccepted() }
            jsonPath("$.status") { value("PENDING") }
        }.andReturn().response.contentAsString.let(::json)
        val id = submitted.get("id").asString()
        val trackingToken = submitted.get("accessToken").asString()
        fun track() = mvc.post("/api/v1/auth/registration-requests/$id/status") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"accessToken":"$trackingToken"}"""
        }
        track().andExpect { status { isOk() }; jsonPath("$.status") { value("PENDING") } }
        assertThat(users.findByLogin("a.voronov")).isNull()
        mvc.registrationLogin("a.voronov", "Vorona2026").andExpect { status { isUnauthorized() } }

        val bankToken = tokenFor("analyst")
        val queueResponse = mvc.get("/api/v1/bank/registration-requests") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        val queue = mapper.readTree(queueResponse)
        assertThat((0 until queue.size()).map { queue.get(it).get("id").asString() }).contains(id)
        val item = (0 until queue.size()).map { queue.get(it) }.single { it.get("id").asString() == id }
        assertThat(item.get("position").asString()).isEqualTo(position)
        assertThat(item.get("hasSeparatePassportPages").asBoolean()).isFalse()
        mvc.get("/api/v1/bank/registration-requests/$id/passport/3") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect { status { isNotFound() } }

        mvc.get("/api/v1/bank/registration-requests/$id/passport/2") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect {
            status { isOk() }
            content { contentType(MediaType.IMAGE_JPEG) }
        }

        mvc.approveRegistration(id, bankToken).andExpect { status { isNoContent() } }
        track().andExpect { status { isOk() }; jsonPath("$.status") { value("APPROVED") } }
        mvc.get("/api/v1/bank/registration-requests/$id/passport/2") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect { status { isNotFound() } }

        val session = mvc.registrationLogin("A.Voronov", "Vorona2026").andExpect {
            status { isOk() }
            jsonPath("$.user.fullName") { value("Воронов Алексей Иванович") }
            jsonPath("$.user.position") { value(position) }
        }.andReturn().response.contentAsString
        val token = json(session).get("accessToken").asString()

        mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.inn") { value(inn) }
            jsonPath("$.headName") { exists() }
        }
        // Повторно подключить ту же компанию нельзя — нужно войти
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect { jsonPath("$.alreadyRegistered") { value(true) } }
        mvc.submitRegistration(body(inn, "a.voronov2", "other@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMPANY_ALREADY_REGISTERED") }
        }
    }

    @Test
    fun `ошибки по каждому полю, ИНН с неверной контрольной суммой`() {
        val response = mvc.submitRegistration("{}").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_ERROR") }
        }.andReturn().response.contentAsString
        val fields = json(response).get("details").let { d -> (0 until d.size()).map { d.get(it).get("field").asString() } }
        assertThat(fields).contains("inn", "lastName", "firstName", "position", "phone", "email", "login", "password",
            "personalDataConsent", "authorityConfirmed")

        val valid = TaxpayerId.completeCompany("019965432")
        val broken = valid.dropLast(1) + ((valid.last().digitToInt() + 1) % 10)
        mvc.get("/api/v1/auth/registration/company") { param("inn", broken) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("BAD_INN") }
        }
    }

    @Test
    fun `занятый логин и уже подключённая демо-компания`() {
        mvc.submitRegistration(body(TaxpayerId.completeCompany("019922333"), "analyst", "new@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("LOGIN_TAKEN") }
        }
        mvc.submitRegistration(body("0199100220", "metal.owner", "metal@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMPANY_ALREADY_REGISTERED") }
        }
    }

    @Test
    fun `мобильный номер приводится к виду +79XXXXXXXXX`() {
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("8 (912) 345-67-89")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 (900) 253-34-43")).isEqualTo("+79002533443")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 912 345 67 89")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("9123456789")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 495 123 45 67")).isNull()
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("12345")).isNull()
    }
}
