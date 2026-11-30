package ee.tlu.platform.web

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus

/** Writes RFC 9457 problem details from servlet filters, where @RestControllerAdvice does not apply. */
class ProblemWriter {
    fun write(response: HttpServletResponse, status: HttpStatus, detail: String) {
        response.status = status.value()
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        val escaped = detail.replace("\\", "\\\\").replace("\"", "\\\"")
        response.writer.write("""{"type":"about:blank","title":"${status.reasonPhrase}","status":${status.value()},"detail":"$escaped"}""")
    }
}
