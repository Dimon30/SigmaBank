package ru.smartcredit.api.runtime

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.get
import ru.smartcredit.api.ApiTest

@SpringBootTest(properties=["app.runtime.role=document","app.demo-mode=false"])
class WorkerIsolationTest : ApiTest() {
    @Test fun `worker rejects business and event endpoints but stays observable`() {
        mvc.get("/api/v1/products") { with(jwt()) }.andExpect { status { isForbidden() } }
        mvc.get("/api/v1/events/stream") { with(jwt()) }.andExpect { status { isForbidden() } }
        mvc.get("/actuator/health").andExpect { status { isOk() } }
    }
}
