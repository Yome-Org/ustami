package org.ustami

import java.time.OffsetDateTime
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** A refusal with a stable code. The client chooses the text for the learner. */
class ApiError(val status: HttpStatus, val code: String, val retryAt: OffsetDateTime? = null) : RuntimeException(code, null, false, false) {
    fun body(): Map<String, String> = buildMap {
        put("code", code)
        retryAt?.let { put("retry_at", it.toString()) }
    }
}

fun invalid(code: String): Nothing = throw ApiError(HttpStatus.BAD_REQUEST, code)
fun missing(): Nothing = throw ApiError(HttpStatus.NOT_FOUND, "not_found")

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler
    fun refused(error: ApiError): ResponseEntity<Map<String, String>> = ResponseEntity.status(error.status).body(error.body())
}
