package ru.smartcredit.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.UserRepository
import java.util.UUID

@Transactional
class SqlParameterBindingTest : ApiTest() {
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `вход различает имена с апострофом и без него`() {
        val fixture = users.findByLogin("demo-metal")!!
        val login = "o'neil-${UUID.randomUUID()}"
        val id = UUID.randomUUID()
        assertThat(users.insert(fixture.copy(id = id, login = login, demoOrder = null, demoScenario = null,
            email = null, phone = null))).isTrue()

        fun signIn(name: String) = mvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(mapOf("login" to name, "password" to "demo1234"))
        }

        signIn(login).andExpect {
            status { isOk() }
            jsonPath("$.user.id") { value(id.toString()) }
        }
        signIn(login.replace("'", "")).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("BAD_CREDENTIALS") }
            jsonPath("$.accessToken") { doesNotExist() }
        }
    }

    @Test
    fun `название сохраняется буквально и только в профиле своей компании`() {
        val owner = tokenFor("demo-metal")
        val other = tokenFor("demo-coffee")
        val path = "/api/v1/client/company"
        val brand = "L'Atelier & Fils"
        fun profile(token: String) = mapper.readTree(mvc.get(path) { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString)

        val previous = profile(other)
        mvc.put(path) {
            header("Authorization", "Bearer $owner")
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(mapOf("brand" to brand))
        }.andExpect { status { isOk() } }
        assertThat(profile(owner).get("brand").asString()).isEqualTo(brand)
        assertThat(profile(other)).isEqualTo(previous)
    }

    @Test
    fun `поиск по номеру учитывает апостроф проценты и подчёркивание буквально`() {
        val owner = tokenFor("demo-metal")
        val prefix = UUID.randomUUID().toString().take(8)
        fun review(number: String): UUID {
            val id = draft(owner)
            jdbc.sql("update applications set number = :number, status = 'MANUAL_REVIEW', submitted_at = now() where id = :id")
                .param("number", number).param("id", id).update()
            return id
        }

        val exact = "${prefix}O'N%_1"
        val matched = review(exact)
        review("${prefix}O'NAB1")
        val analyst = tokenFor("analyst")
        mvc.get("/api/v1/bank/applications") {
            header("Authorization", "Bearer $analyst")
            param("group", "REVIEW")
            param("q", exact)
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(matched.toString()) }
        }
    }

    @Test
    fun `повтор черновика различает ключи и их владельцев`() {
        val owner = tokenFor("demo-metal")
        val other = tokenFor("demo-coffee")
        val key = "order-o'neil-${UUID.randomUUID()}"
        val original = draft(owner, key)
        assertThat(draft(owner, key)).isEqualTo(original)
        assertThat(draft(owner, key.replace("'", ""))).isNotEqualTo(original)
        assertThat(draft(other, key)).isNotEqualTo(original)
        mvc.get("/api/v1/client/applications/$original") { header("Authorization", "Bearer $other") }
            .andExpect { status { isNotFound() } }
    }

    private fun draft(token: String, key: String? = null): UUID {
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            if (key != null) header("Idempotency-Key", key)
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response
        return UUID.fromString(apiJson(response.contentAsString).get("id").asString())
    }
}
