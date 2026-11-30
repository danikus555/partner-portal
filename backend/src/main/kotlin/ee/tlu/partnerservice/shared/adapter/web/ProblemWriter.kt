package ee.tlu.partnerservice.shared.adapter.web

import ee.tlu.partnerservice.api.model.ProblemDto
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/** Writes RFC 9457 problem details from filters, where @RestControllerAdvice does not apply. */
@Component
class ProblemWriter(private val json: JsonMapper) {
    fun write(response: HttpServletResponse, status: HttpStatus, detail: String) {
        response.status = status.value()
        response.contentType = "application/problem+json"
        response.characterEncoding = "UTF-8"
        response.writer.write(json.writeValueAsString(ProblemDto(type = "about:blank", title = status.reasonPhrase, status = status.value(), detail = detail)))
    }
}
