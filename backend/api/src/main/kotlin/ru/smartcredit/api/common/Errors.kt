package ru.smartcredit.api.common

import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.async.AsyncRequestTimeoutException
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
    fun api(e: ApiException) = response(e.status, e.code, e.message.orEmpty(), e.details)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun validation(e: MethodArgumentNotValidException) = response(
        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте заполнение полей",
        e.bindingResult.fieldErrors.map { FieldProblem(it.field, it.defaultMessage ?: "некорректное значение") },
    )

    @ExceptionHandler(HttpMessageNotReadableException::class, MethodArgumentTypeMismatchException::class)
    fun unreadable(e: Exception) =
        response(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Некорректный формат запроса", null)

    @ExceptionHandler(MissingRequestHeaderException::class)
    fun missingHeader(e: MissingRequestHeaderException) =
        response(HttpStatus.BAD_REQUEST, "MISSING_HEADER", "Нужен заголовок ${e.headerName}", null)

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun tooLarge(e: MaxUploadSizeExceededException) =
        response(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "Файл больше 10 МБ", null)

    @ExceptionHandler(MissingServletRequestPartException::class, MultipartException::class)
    fun badMultipart(e: Exception) =
        response(HttpStatus.BAD_REQUEST, "NO_FILE", "Проверьте multipart-запрос и приложите обязательные файлы", null)

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun unsupportedMethod(e: HttpRequestMethodNotSupportedException): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(e.statusCode).headers(e.headers)
            .body(ErrorResponse("METHOD_NOT_ALLOWED", "Этот HTTP-метод недоступен для ресурса"))

    @ExceptionHandler(NoResourceFoundException::class)
    fun noResource(e: NoResourceFoundException) =
        response(HttpStatus.NOT_FOUND, "NOT_FOUND", "Ресурс не найден", null)

    // A closed SSE socket cannot receive an error response; it is normal client lifecycle.
    @ExceptionHandler(org.springframework.web.context.request.async.AsyncRequestNotUsableException::class)
    fun disconnected() = Unit

    @ExceptionHandler(AsyncRequestTimeoutException::class)
    fun asyncTimeout(e: AsyncRequestTimeoutException, response: HttpServletResponse) {
        if (!response.isCommitted) response.status = e.statusCode.value()
    }

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ErrorResponse> {
        log.error("Необработанная ошибка", e)
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Что-то пошло не так. Мы уже разбираемся", null)
    }

    /** Все обработчики возвращают один контракт; исключение не попадает в тело ответа. */
    private fun response(status: HttpStatus, code: String, message: String, details: Any?): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(status).body(ErrorResponse(code, message, details))

}
