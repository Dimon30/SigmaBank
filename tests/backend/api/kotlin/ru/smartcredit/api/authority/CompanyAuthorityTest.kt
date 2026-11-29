package ru.smartcredit.api.authority

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.approveRegistration
import ru.smartcredit.api.registrationLogin
import ru.smartcredit.api.submitRegistration
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.fns.TaxpayerId
import java.util.UUID

@Transactional
class CompanyAuthorityTest : ApiTest() {
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var authority: CompanyAuthority
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var demoSeed: DemoCompanyAuthorities
    @Autowired private lateinit var reviews: AuthorityReviews

    @Test
    fun `демоподтверждение действует только в деморежиме и повторный запуск не снимает отзыв`() {
        val client = users.findByLogin("demo-metal")!!
        val representative = CurrentUser(client.id, client.role, client.companyId, client.fullName)
        assertThat(authority.isConfirmed(representative)).isTrue()
        assertThat(CompanyAuthority(jdbc, AppProperties(demoMode = false)).isConfirmed(representative)).isFalse()
        val head = users.findByLogin("head")!!
        val reviewer = CurrentUser(head.id, head.role, head.companyId, head.fullName)
        val record = reviews.list(reviewer, AuthorityStatus.CONFIRMED, 0).items.first { it.inn == "0199100220" }
        reviews.decide(reviewer, record.id, AuthorityDecision(AuthorityAction.REVOKE, record.version))
        demoSeed.run(DefaultApplicationArguments())
        assertThat(authority.isConfirmed(representative)).isFalse()
    }

    @Test
    fun `заявление представителя о полномочиях требует решения назначенного руководителя`() {
        val inn = TaxpayerId.completeCompany("019916120")
        val registration = mvc.submitRegistration("""{"inn":"$inn","firstName":"Пётр","lastName":"Петров","position":"Генеральный директор",
            "phone":"+79123455678","email":"authority-test@example.org","login":"authority-test","password":"Sigmatest2033",
            "personalDataConsent":true,"authorityConfirmed":true}""").andExpect {
            status { isAccepted() }
            jsonPath("$.status") { value("PENDING") }
        }.andReturn().response
        val analyst = tokenFor("analyst")
        val registrationId = mapper.readTree(registration.contentAsByteArray).get("id").asString()
        mvc.approveRegistration(registrationId, analyst).andExpect { status { isNoContent() } }
        val session = mvc.registrationLogin("authority-test", "Sigmatest2033").andExpect { status { isOk() } }.andReturn().response
        val customer = mapper.readTree(session.contentAsByteArray).get("accessToken").asString()
        val client = users.findByLogin("authority-test")!!
        val actor = CurrentUser(client.id, client.role, client.companyId, client.fullName)
        val id = jdbc.sql("select id from company_authorities where representative_id=:user")
            .param("user", client.id).query(UUID::class.java).single()
        val head = tokenFor("head")
        assertThat(authority.isConfirmed(actor)).isFalse()

        fun decide(token: String, action: String, version: Int) = mvc.post("/api/v1/bank/company-authorities/$id/decision") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"action":"$action","version":$version}"""
        }
        for (wrong in listOf(analyst, customer)) {
            mvc.get("/api/v1/bank/company-authorities") { header("Authorization", "Bearer $wrong") }
                .andExpect { status { isForbidden() } }
            decide(wrong, "CONFIRM", 0).andExpect { status { isForbidden() } }
        }
        val anotherHead = users.findByLogin("head")!!.copy(id = UUID.randomUUID(), login = "authority-other-head",
            email = null, demoOrder = 901, demoScenario = "Проверка изоляции")
        users.insert(anotherHead)
        val other = tokenFor(anotherHead.login)
        mvc.get("/api/v1/bank/company-authorities") { header("Authorization", "Bearer $other") }
            .andExpect { status { isOk() }; jsonPath("$.items[?(@.inn == '$inn')]") { isEmpty() } }
        decide(other, "CONFIRM", 0).andExpect { status { isNotFound() } }
        decide(head, "CONFIRM", 0).andExpect { status { isOk() }; jsonPath("$.status") { value("CONFIRMED") } }
        assertThat(authority.isConfirmed(actor)).isTrue()
        assertThat(authority.isConfirmed(actor.copy(companyId = UUID.randomUUID()))).isFalse()
        assertThat(authority.isConfirmed(actor.copy(role = Role.SALES_AGENT))).isFalse()
        decide(head, "REVOKE", 0).andExpect { status { isConflict() } }
        jdbc.sql("update users set role='UNDERWRITER' where login='head'").update()
        decide(head, "REVOKE", 1).andExpect { status { isNotFound() } }
        decide(other, "REVOKE", 1).andExpect { status { isOk() } }
        assertThat(authority.isConfirmed(actor)).isFalse()
        assertThat(jdbc.sql("select version from company_authority_decisions where authority_id=:id order by version")
            .param("id", id).query(Int::class.javaObjectType).list()).containsExactly(1, 2)
    }
}
