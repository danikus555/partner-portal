package ee.tlu.platform.kernel

/** Portal roles. ACCOUNT_WRITER is the service role the partner service uses towards the account service. */
enum class Role { PARTNER_MANAGER, ACCESS_APPROVER, AUDITOR, ACCOUNT_WRITER }

/** Who performs an action. The id is a TLÜ staff identifier from the identity provider, never a personal code. */
data class Actor(val id: String, val roles: Set<Role> = emptySet()) {
    fun has(role: Role) = role in roles

    companion object {
        val SYSTEM = Actor("system")
        val PUBLIC_REGISTRATION = Actor("public-registration")
    }
}
