package ru.smartcredit.api.application.web

import org.springframework.web.bind.annotation.*
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.runtime.BackgroundJobs
import java.util.UUID

@RestController
class SigningStatusController(private val access: ApplicationAccess, private val jobs: BackgroundJobs) {
    @GetMapping("/api/v1/client/applications/{id}/signing")
    fun state(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): Map<String,String> {
        access.load(CurrentUser.from(jwt),id)
        return mapOf("state" to (jobs.state("sign:$id") ?: "NONE"))
    }
}
