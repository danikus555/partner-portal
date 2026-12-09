package ee.tlu.partnerservice.partner.application

import java.time.LocalDate

data class ContactInput(val firstName: String, val lastName: String, val email: String, val phone: String?) {
    override fun toString() = "ContactInput(***)"
}

data class ProposedWorkerInput(
    val firstName: String,
    val lastName: String,
    val email: String,
    val workDescription: String?,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
    val suggestedRole: ee.tlu.partnerservice.partner.domain.SuggestedRole? = null,
) {
    override fun toString() = "ProposedWorkerInput(***)"
}

data class RegisterPartnerCommand(
    val registryCode: String,
    val name: String,
    val tluOwnerId: String,
    val contacts: List<ContactInput>,
    val work: ee.tlu.partnerservice.partner.domain.IntendedWork? = null,
)

data class SelfRegistrationCommand(
    val registryCode: String,
    val name: String,
    val contact: ContactInput,
    val tluContactEmail: String?,
    val proposedWorkers: List<ProposedWorkerInput>,
    val privacyNoticeAccepted: Boolean,
    val work: ee.tlu.partnerservice.partner.domain.IntendedWork? = null,
)

/** P1.2: tells the caller whether the partner was created or already existed. */
data class RegistrationOutcome(val partner: ee.tlu.partnerservice.partner.domain.Partner, val created: Boolean)
