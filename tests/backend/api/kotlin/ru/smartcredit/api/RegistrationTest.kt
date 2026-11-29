package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import ru.smartcredit.fns.TaxpayerId
import tools.jackson.databind.JsonNode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class RegistrationTest : ApiTest() {

    private fun body(inn: String, login: String, email: String, extra: String = "") = """
        {"inn":"$inn","lastName":"воронов","firstName":"Алексей","middleName":"Иванович","position":"Генеральный директор",
         "phone":"8 (912) 345-67-89","email":"$email","login":"$login","password":"Vorona2026",
         "personalDataConsent":true,"authorityConfirmed":true $extra}
    """.trimIndent()

    private fun register(json: String) = mvc.multipart("/api/v1/auth/register") {
        file(MockMultipartFile("request", "request.json", MediaType.APPLICATION_JSON_VALUE, json.toByteArray()))
        file(MockMultipartFile("passportSpread", "spread.png", MediaType.IMAGE_PNG_VALUE, passportPhoto()))
    }

    private fun json(s: String): JsonNode = apiJson(s)

    private fun passportPhoto(): ByteArray = ByteArrayOutputStream().use { output ->
        ImageIO.write(BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB), "png", output)
        output.toByteArray()
    }

    @Test
    fun `регистрация — заявка ожидает проверки, после одобрения создаётся учётка`() {
        val inn = TaxpayerId.completeCompany("019910099")
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect {
            status { isOk() }
            jsonPath("$.kind") { value("UL") }
            jsonPath("$.name") { value("ООО \"ТЕСТ\"") }
            jsonPath("$.active") { value(true) }
            jsonPath("$.alreadyRegistered") { value(false) }
            jsonPath("$.positions[0]") { value("Генеральный директор") }
        }

        val response = register(body(inn, "a.voronov", "a.voronov@example.com").replace("Генеральный директор", "Руководитель отдела закупок")).andExpect { status { isAccepted() } }
            .andReturn().response.contentAsString
        val id = json(response).get("id").asString()
        val accessToken = json(response).get("accessToken").asString()
        assertThat(json(response).get("status").asString()).isEqualTo("PENDING")

        mvc.post("/api/v1/auth/registration-requests/$id/status") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"accessToken":"$accessToken"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.status") { value("PENDING") }
        }

        mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"a.voronov","password":"Vorona2026"}"""
        }.andExpect { status { isUnauthorized() } }

        val bankToken = tokenFor("analyst")
        val queueResponse = mvc.get("/api/v1/bank/registration-requests") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString
        val queue = mapper.readTree(queueResponse)
        assertThat((0 until queue.size()).map { queue.get(it).get("id").asString() }).contains(id)
        val item = (0 until queue.size()).map { queue.get(it) }.single { it.get("id").asString() == id }
        assertThat(item.get("position").asString()).isEqualTo("Руководитель отдела закупок")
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

        mvc.post("/api/v1/bank/registration-requests/$id/decision") {
            header("Authorization", "Bearer $bankToken")
            contentType = MediaType.APPLICATION_JSON
            content = """{"approved":true,"rejectionMessage":null}"""
        }.andExpect { status { isNoContent() } }

        mvc.post("/api/v1/auth/registration-requests/$id/status") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"accessToken":"$accessToken"}"""
        }.andExpect { jsonPath("$.status") { value("APPROVED") } }

        mvc.get("/api/v1/bank/registration-requests/$id/passport/2") {
            header("Authorization", "Bearer $bankToken")
        }.andExpect { status { isNotFound() } }

        val token = mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"login":"A.Voronov","password":"Vorona2026"}"""
        }.andExpect { status { isOk() } }.andReturn().response.contentAsString.let { json(it).get("accessToken").asString() }

        mvc.get("/api/v1/client/company") { header("Authorization", "Bearer $token") }.andExpect {
            status { isOk() }
            jsonPath("$.inn") { value(inn) }
            jsonPath("$.headName") { exists() }
        }

        // После одобрения повторно подключить компанию нельзя — нужно войти
        mvc.get("/api/v1/auth/registration/company") { param("inn", inn) }.andExpect { jsonPath("$.alreadyRegistered") { value(true) } }
        register(body(inn, "a.voronov2", "other@example.com")).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("COMPANY_ALREADY_REGISTERED") }
        }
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
        register(body(TaxpayerId.completeCompany("019910088"), "analyst", "new@example.com")).andExpect {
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
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 (900) 253-34-43")).isEqualTo("+79002533443")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 912 345 67 89")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("9123456789")).isEqualTo("+79123456789")
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("+7 495 123 45 67")).isNull()
        assertThat(ru.smartcredit.api.auth.RegistrationValidation.phone("12345")).isNull()
    }
}
