package ee.tlu.partnerservice.agreement.adapter.archive

import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import org.slf4j.LoggerFactory

/**
 * The document register before it is connected (portal.document-register.enabled=false, the default):
 * documents stay in PostgreSQL and "Send to document register" is refused. The type, base URL, user and
 * password are already read from configuration, so only a new adapter is needed once the API is known.
 */
class NotConnectedDocumentRegister(override val name: String) : DocumentArchive {
    private val log = LoggerFactory.getLogger(javaClass)

    override val connected = false

    override fun send(document: AgreementDocument, content: ByteArray): Boolean {
        log.info("{} is not connected; document {} stays in the portal database", name, document.id)
        return false
    }
}
