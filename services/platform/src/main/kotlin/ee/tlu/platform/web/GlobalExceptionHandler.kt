package ee.tlu.platform.web

import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.ForbiddenActionException
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.NotFoundException
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.servlet.resource.NoResourceFoundException
import java.net.URI

data class FieldProblem(val field: String, val message: String)

/**
 * Maps errors to RFC 9457 problem details. Never returns stack traces, SQL or input values
 * (OWASP: no information leakage); unexpected errors carry only the request id for support.
 */
@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(NotFoundException::class)
    fun notFound(e: NotFoundException, req: HttpServletRequest) = problem(HttpStatus.NOT_FOUND, e.message, req)

    @ExceptionHandler(BusinessRuleViolation::class)
    fun rule(e: BusinessRuleViolation, req: HttpServletRequest) =
        problem(HttpStatus.CONFLICT, e.message, req, type = "urn:tlu:${e.code.lowercase().replace('_', '-')}")

    @ExceptionHandler(OptimisticLockingFailureException::class)
    fun stale(req: HttpServletRequest) = problem(HttpStatus.CONFLICT, "The resource was changed by someone else; reload and try again", req)

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun integrity(req: HttpServletRequest) = problem(HttpStatus.CONFLICT, "The change conflicts with existing data", req)

    @ExceptionHandler(InvalidInputException::class)
    fun invalid(e: InvalidInputException, req: HttpServletRequest) =
        problem(HttpStatus.BAD_REQUEST, "Validation failed", req, listOf(FieldProblem(e.field, e.message ?: "invalid")))

    @ExceptionHandler(ForbiddenActionException::class)
    fun forbidden(e: ForbiddenActionException, req: HttpServletRequest) = problem(HttpStatus.FORBIDDEN, e.message, req)

    @ExceptionHandler(AccessDeniedException::class)
    fun denied(req: HttpServletRequest) = problem(HttpStatus.FORBIDDEN, "Not allowed for your role", req)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun beanValidation(e: MethodArgumentNotValidException, req: HttpServletRequest) =
        problem(HttpStatus.BAD_REQUEST, "Validation failed", req, e.bindingResult.fieldErrors.map { FieldProblem(it.field, it.defaultMessage ?: "invalid") })

    @ExceptionHandler(HandlerMethodValidationException::class)
    fun methodValidation(e: HandlerMethodValidationException, req: HttpServletRequest) =
        problem(HttpStatus.BAD_REQUEST, "Validation failed", req, e.parameterValidationResults.flatMap { r ->
            r.resolvableErrors.map { FieldProblem(r.methodParameter.parameterName ?: "parameter", it.defaultMessage ?: "invalid") }
        })

    @ExceptionHandler(ConstraintViolationException::class)
    fun constraint(e: ConstraintViolationException, req: HttpServletRequest) =
        problem(HttpStatus.BAD_REQUEST, "Validation failed", req, e.constraintViolations.map { FieldProblem(it.propertyPath.toString(), it.message) })

    @ExceptionHandler(HttpMessageNotReadableException::class, MethodArgumentTypeMismatchException::class, MissingServletRequestPartException::class)
    fun unreadable(req: HttpServletRequest) = problem(HttpStatus.BAD_REQUEST, "Malformed request", req)

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun tooLarge(req: HttpServletRequest) = problem(HttpStatus.CONTENT_TOO_LARGE, "The file is too large", req)

    @ExceptionHandler(IllegalArgumentException::class)
    fun illegalArgument(req: HttpServletRequest) = problem(HttpStatus.BAD_REQUEST, "Invalid request", req)

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun method(req: HttpServletRequest) = problem(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed", req)

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun mediaType(req: HttpServletRequest) = problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported content type", req)

    @ExceptionHandler(NoResourceFoundException::class)
    fun noResource(req: HttpServletRequest) = problem(HttpStatus.NOT_FOUND, "Not found", req)

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception, req: HttpServletRequest): ResponseEntity<ProblemDetail> {
        log.error("Unexpected error on {} {}", req.method, req.requestURI, e)
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error. Request id: ${MDC.get(CorrelationIdFilter.MDC_KEY)}", req)
    }

    private fun problem(
        status: HttpStatus, detail: String?, req: HttpServletRequest, errors: List<FieldProblem>? = null, type: String = "about:blank",
    ): ResponseEntity<ProblemDetail> {
        val body = ProblemDetail.forStatusAndDetail(status, detail ?: status.reasonPhrase).apply {
            this.type = URI.create(type)
            this.instance = URI.create(req.requestURI)
            if (errors != null) setProperty("errors", errors)
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body)
    }
}
