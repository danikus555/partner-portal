package ee.tlu.partnerservice.agreement.adapter.archive

import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import org.slf4j.LoggerFactory

/**
 * Placeholder until the WebDesktop API is known. With portal.webdesktop.enabled=false (the default)
 * documents stay in PostgreSQL. The base URL, user and password are already read from configuration
 * so that only this class has to change when the API is available.
 */
class DisabledWebDesktopArchive : DocumentArchive {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(document: AgreementDocument, content: ByteArray): Boolean {
        log.info("WebDesktop hand-over is disabled; document {} stays in the portal database", document.id)
        return false
    }
}
