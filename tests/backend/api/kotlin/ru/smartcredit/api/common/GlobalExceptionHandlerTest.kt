package ru.smartcredit.api.common

import jakarta.servlet.http.HttpServletResponse
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.boot.test.context.TestComponent
import org.springframework.core.MethodParameter
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.async.AsyncRequestTimeoutException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.resource.NoResourceFoundException

class GlobalExceptionHandlerTest {
    private val mvc = MockMvcBuilders.standaloneSetup(ErrorProbe())
        .setControllerAdvice(GlobalExceptionHandler()).build()

    @ParameterizedTest
    @CsvSource(
        "business,409,ALREADY_DONE,Операция уже выполнена",
        "validation,400,VALIDATION_ERROR,Проверьте заполнение полей",
        "size,413,FILE_TOO_LARGE,Файл больше 10 МБ",
        "multipart,400,NO_FILE,Проверьте multipart-запрос и приложите обязательные файлы",
        "resource,404,NOT_FOUND,Ресурс не найден",
        "unexpected,500,INTERNAL_ERROR,Что-то пошло не так. Мы уже разбираемся",
    )
    fun `исключения сохраняют HTTP статус и безопасный JSON контракт`(kind: String, status: Int, code: String, message: String) {
        val response = mvc.get("/error/$kind").andExpect {
            status { isEqualTo(status) }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
            jsonPath("$.code") { value(code) }
            jsonPath("$.message") { value(message) }
            when (kind) {
                "business" -> jsonPath("$.details.currentVersion") { value(3) }
                "validation" -> {
                    jsonPath("$.details[0].field") { value("name") }
                    jsonPath("$.details[0].message") { value("Укажите имя") }
                }
                else -> jsonPath("$.details") { isEmpty() }
            }
        }.andReturn().response.contentAsString
        assertThat(response).doesNotContain("internal diagnostic", "IllegalStateException", "stackTrace")
    }

    @Test
    fun `неверный JSON и тип параметра не раскрывают технические детали`() {
        mvc.post("/input") { contentType = MediaType.APPLICATION_JSON; content = "{]" }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("BAD_REQUEST") }
            jsonPath("$.message") { value("Некорректный формат запроса") }
        }
        mvc.get("/number") { param("value", "wrong") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("BAD_REQUEST") }
        }
    }

    @Test
    fun `отсутствующие заголовок и файл сохраняют подсказки для клиента`() {
        mvc.get("/header").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("MISSING_HEADER") }
            jsonPath("$.message") { value("Нужен заголовок If-Match") }
        }
        mvc.multipart("/file").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("NO_FILE") }
        }
    }

    @Test
    fun `отключение SSE не записывает JSON ошибку в закрытое соединение`() {
        mvc.get("/error/disconnect").andExpect { content { string("") } }
    }

    @Test
    fun `тайм-аут сохраняет отправленные события и статус открытого потока`() {
        mvc.get("/stream-timeout") { param("started", "true") }.andExpect {
            status { isOk() }
            content { string(":ping\n\n") }
        }
    }

    @Test
    fun `тайм-аут до начала ответа возвращает 503`() {
        mvc.get("/stream-timeout") { param("started", "false") }.andExpect {
            status { isServiceUnavailable() }
            content { string("") }
        }
    }

    data class Input(val name: String)

    @TestComponent
    @RestController
    class ErrorProbe {
        @GetMapping("/stream-timeout")
        fun streamTimeout(@RequestParam started: Boolean, response: HttpServletResponse) {
            if (started) {
                response.contentType = MediaType.TEXT_EVENT_STREAM_VALUE
                response.writer.write(":ping\n\n")
                response.flushBuffer()
            }
            throw AsyncRequestTimeoutException()
        }

        @GetMapping("/error/{kind}")
        fun error(@PathVariable kind: String): String = when (kind) {
            "business" -> throw ConflictException("ALREADY_DONE", "Операция уже выполнена", mapOf("currentVersion" to 3))
            "validation" -> {
                val binding = BeanPropertyBindingResult(Input(""), "input")
                binding.addError(FieldError("input", "name", "Укажите имя"))
                val method = javaClass.getMethod("input", Input::class.java)
                throw MethodArgumentNotValidException(MethodParameter(method, 0), binding)
            }
            "disconnect" -> throw org.springframework.web.context.request.async.AsyncRequestNotUsableException("Disconnected")
            "size" -> throw MaxUploadSizeExceededException(10 * 1024 * 1024)
            "multipart" -> throw MultipartException("internal diagnostic")
            "resource" -> throw NoResourceFoundException(HttpMethod.GET, "/missing", "internal diagnostic")
            else -> throw IllegalStateException("internal diagnostic")
        }

        @PostMapping("/input")
        fun input(@RequestBody body: Input) = body

        @GetMapping("/number")
        fun number(@RequestParam value: Int) = value

        @GetMapping("/header")
        fun header(@RequestHeader("If-Match") version: String) = version

        @PostMapping("/file")
        fun file(@RequestPart("file") file: MultipartFile) = file.originalFilename
    }
}
