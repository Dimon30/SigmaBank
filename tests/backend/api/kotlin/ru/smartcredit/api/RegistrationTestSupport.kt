package ru.smartcredit.api

import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

private val syntheticPage = ByteArrayOutputStream().use { output ->
    ImageIO.write(BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB), "png", output)
    output.toByteArray()
}

internal fun MockMvc.submitRegistration(request: String) = multipart("/api/v1/auth/register") {
    file(MockMultipartFile("request", "request.json", MediaType.APPLICATION_JSON_VALUE, request.encodeToByteArray()))
    for (page in listOf("passportPage2", "passportPage3")) {
        file(MockMultipartFile(page, "$page.png", MediaType.IMAGE_PNG_VALUE, syntheticPage))
    }
}

internal fun MockMvc.approveRegistration(id: String, reviewerToken: String) =
    post("/api/v1/bank/registration-requests/$id/decision") {
        header("Authorization", "Bearer $reviewerToken")
        contentType = MediaType.APPLICATION_JSON
        content = """{"approved":true}"""
    }

internal fun MockMvc.registrationLogin(login: String, password: String) = post("/api/v1/auth/login") {
    contentType = MediaType.APPLICATION_JSON
    content = """{"login":"$login","password":"$password"}"""
}
