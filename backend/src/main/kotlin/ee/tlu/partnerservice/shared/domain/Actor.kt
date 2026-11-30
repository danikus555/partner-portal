package ee.tlu.partnerservice.shared.domain

enum class Role { PARTNER_MANAGER, ACCESS_APPROVER, AUDITOR }

/** Who performs an action. The id is a TLÜ staff identifier from the identity provider, never a personal code. */
data class Actor(val id: String, val roles: Set<Role> = emptySet()) {
    fun has(role: Role) = role in roles

    companion object {
        val SYSTEM = Actor("system")
        val PUBLIC_REGISTRATION = Actor("public-registration")
    }
}
