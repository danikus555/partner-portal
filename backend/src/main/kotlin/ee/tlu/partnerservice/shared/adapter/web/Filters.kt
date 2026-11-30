package ee.tlu.partnerservice.shared.adapter.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Correlates log lines of one request. Accepts a safe incoming X-Request-Id or creates one. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class CorrelationIdFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val incoming = request.getHeader(HEADER)
        val id = if (incoming != null && SAFE.matches(incoming)) incoming else UUID.randomUUID().toString()
        MDC.put(MDC_KEY, id)
        response.setHeader(HEADER, id)
        try {
            chain.doFilter(request, response)
        } finally {
            MDC.remove(MDC_KEY)
        }
    }

    companion object {
        const val HEADER = "X-Request-Id"
        const val MDC_KEY = "requestId"
        private val SAFE = Regex("^[A-Za-z0-9-]{8,64}$")
    }
}

/**
 * Fixed-window rate limit per client IP for the public (unauthenticated) endpoints.
 * In-memory and per instance: enough for the MVP, replace with a gateway limit in production.
 */
class PublicRateLimitFilter(private val perMinute: Int, private val problems: ProblemWriter) : OncePerRequestFilter() {
    private val windows = ConcurrentHashMap<String, Window>()

    private class Window(val minute: Long, var count: Int)

    override fun shouldNotFilter(request: HttpServletRequest) = !request.requestURI.startsWith("/api/v1/public/")

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val minute = System.currentTimeMillis() / 60_000
        if (windows.size > 10_000) windows.entries.removeIf { it.value.minute != minute }
        val window = windows.compute(request.remoteAddr) { _, w -> if (w == null || w.minute != minute) Window(minute, 1) else w.apply { count++ } }!!
        if (window.count > perMinute) {
            response.setHeader("Retry-After", "60")
            problems.write(response, HttpStatus.TOO_MANY_REQUESTS, "Too many requests, try again later")
            return
        }
        chain.doFilter(request, response)
    }
}
