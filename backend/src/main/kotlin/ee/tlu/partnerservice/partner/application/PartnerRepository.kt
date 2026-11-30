package ee.tlu.partnerservice.partner.application

import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import java.util.UUID

/** Outbound port. Implemented by the persistence adapter. */
interface PartnerRepository {
    fun findById(id: UUID): Partner?
    fun findByRegistryCode(code: RegistryCode): Partner?
    fun search(query: String?, status: PartnerStatus?, page: PageRequest): Page<Partner>
    fun save(partner: Partner): Partner
}
