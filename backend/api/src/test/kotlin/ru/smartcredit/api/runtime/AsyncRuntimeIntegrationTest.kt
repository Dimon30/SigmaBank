package ru.smartcredit.api.runtime

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.get
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.*
import ru.smartcredit.api.document.usecase.DocumentService
import ru.smartcredit.api.assessment.*
import ru.smartcredit.api.contract.ContractRepository
import ru.smartcredit.api.contract.signing.ContractSigningService
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.fns.reports.*
import java.math.BigDecimal
import java.util.UUID

@SpringBootTest(properties=["app.runtime.asynchronous=true","app.background.enabled=false","app.conveyor.enabled=false"])
class AsyncRuntimeIntegrationTest : ApiTest() {
    @Autowired lateinit var documents: DocumentRepository
    @Autowired lateinit var upload: DocumentService
    @Autowired lateinit var jobs: BackgroundJobs
    @Autowired lateinit var handlers: List<BackgroundHandler>
    @Autowired lateinit var users: UserRepository
    @Autowired lateinit var applications: ApplicationRepository
    @Autowired lateinit var signing: ContractSigningService
    @Autowired lateinit var contracts: ContractRepository
    @Autowired lateinit var assessments: CreditDecisionRepository
    @Autowired lateinit var jdbc: JdbcClient

    private fun draft(): UUID {
        val body=mvc.post("/api/v1/client/applications") {
            header("Authorization","Bearer ${tokenFor("demo-coffee")}")
            contentType=MediaType.APPLICATION_JSON
            content="""{"productCode":"EXPRESS","amount":1000000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return UUID.fromString(apiJson(body).get("id").asString())
    }
    private fun owner(): CurrentUser = users.findByLogin("demo-coffee")!!.let { CurrentUser(it.id,it.role,it.companyId,it.fullName) }
    @Test fun `upload returns before recognition and worker persists recognized revenue`() {
        val id=draft()
        val bytes=ReportPdf.usnDeclaration(UsnDeclarationForm("019910010109","ТЕСТ",DocumentEvidencePolicy.latestYear(),listOf(100000L,200000L,300000L,400000L),BigDecimal("6.0")),"ТЕСТ","20.04.2026")
        val view=upload.upload(owner(),id,"report.pdf",bytes)
        assertThat(view.status).isEqualTo(DocumentStatus.UPLOADED)
        assertThat(view.revenue).isNull()
        val job=jobs.claim("DOCUMENT")!!
        handlers.first { it.kind=="DOCUMENT" }.execute(job)
        assertThat(documents.findById(view.id)!!.status).isEqualTo(DocumentStatus.RECOGNIZED)
        assertThat(jobs.state("document:${view.id}")).isEqualTo("DONE")
    }
    @Test fun `sign request persists prepared contract without password then worker signs once`() {
        val id=draft()
        jdbc.sql("update applications set status='OFFER_ACCEPTED' where id=:id").param("id",id).update()
        val app=applications.findById(id)!!
        val amount=BigDecimal("1000000");val rate=BigDecimal("25.9")
        val terms=OfferTerms("EXPRESS",amount,24,rate,LoanMath.annuityPayment(amount,rate,24))
        val decision=assessments.saveDecision(id,PolicyDecision(Outcome.APPROVED,emptyList(),"Одобрено",terms,null,null,emptyMap()),"SYSTEM",null,null)
        val offer=assessments.saveOffer(id,decision,app.productId!!,terms)
        assessments.setOfferState(offer,"ACTIVE","ACCEPTED")
        signing.sign(owner(),id,"demo1234",UUID.randomUUID().toString())
        assertThat(contracts.findByApplication(id)).isNull()
        val job=jobs.claim("SIGN")!!
        assertThat(job.payload).doesNotContain("demo1234","password")
        handlers.first { it.kind=="SIGN" }.execute(job)
        val signed=contracts.findByApplication(id)!!
        assertThat(signed.signedAt).isNotNull()
        handlers.first { it.kind=="SIGN" }.execute(job)
        assertThat(contracts.findByApplication(id)).isEqualTo(signed)
        assertThat(jobs.state("sign:$id")).isEqualTo("DONE")
        mvc.get("/api/v1/client/applications/$id/signing") {
            header("Authorization","Bearer ${tokenFor("demo-metal")}")
        }.andExpect { status { isNotFound() } }
    }
}
