package ru.smartcredit.api.common

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.servlet.resource.NoResourceFoundException

/** Единый формат ошибки API: { code, message, details }. */
data class ErrorResponse(val code: String, val message: String, val details: Any? = null)

/** Нарушение бизнес-правила или некорректный запрос — с машинным кодом для клиента. */
open class ApiException(
    val status: HttpStatus,
    val code: String,
    message: String,
    val details: Any? = null,
) : RuntimeException(message)

/** message — полная фраза: «Заявка не найдена». */
class NotFoundException(message: String) : ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message)

class ConflictException(code: String, message: String, details: Any? = null) :
    ApiException(HttpStatus.CONFLICT, code, message, details)

class UnprocessableException(code: String, message: String, details: Any? = null) :
    ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code, message, details)

class BadRequestException(code: String, message: String) : ApiException(HttpStatus.BAD_REQUEST, code, message)

/** Поле, не прошедшее проверку: путь в форме и человекочитаемое сообщение. */
data class FieldProblem(val field: String, val message: String)

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun api(e: ApiException) = ResponseEntity.status(e.status).body(ErrorResponse(e.code, e.message.orEmpty(), e.details))

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun validation(e: MethodArgumentNotValidException) = ResponseEntity.badRequest().body(
        ErrorResponse(
            "VALIDATION_ERROR", "Проверьте заполнение полей",
            e.bindingResult.fieldErrors.map { FieldProblem(it.field, it.defaultMessage ?: "некорректное значение") },
        ),
    )

    @ExceptionHandler(HttpMessageNotReadableException::class, MethodArgumentTypeMismatchException::class)
    fun unreadable(e: Exception) =
        ResponseEntity.badRequest().body(ErrorResponse("BAD_REQUEST", "Некорректный формат запроса"))

    @ExceptionHandler(MissingRequestHeaderException::class)
    fun missingHeader(e: MissingRequestHeaderException) =
        ResponseEntity.badRequest().body(ErrorResponse("MISSING_HEADER", "Нужен заголовок ${e.headerName}"))

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun tooLarge(e: MaxUploadSizeExceededException) =
        ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(ErrorResponse("FILE_TOO_LARGE", "Файл больше 10 МБ"))

    @ExceptionHandler(MissingServletRequestPartException::class, MultipartException::class)
    fun badMultipart(e: Exception) =
        ResponseEntity.badRequest().body(ErrorResponse("NO_FILE", "Приложите файл в поле file"))

    @ExceptionHandler(NoResourceFoundException::class)
    fun noResource(e: NoResourceFoundException) =
        ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorResponse("NOT_FOUND", "Ресурс не найден"))

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ErrorResponse> {
        log.error("Необработанная ошибка", e)
        return ResponseEntity.internalServerError()
            .body(ErrorResponse("INTERNAL_ERROR", "Что-то пошло не так. Мы уже разбираемся"))
    }
}
