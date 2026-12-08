package ee.tlu.accountservice.domain

import java.text.Normalizer

/**
 * Account names from a template, e.g. "{firstName}.{lastName}@tlu.ee":
 * "Annika Martinson" -> "annika.martinson@tlu.ee", "Jüri Õun" -> "juri.oun@tlu.ee".
 * Lower case, diacritics removed, spaces become hyphens, other characters dropped.
 * When the name is taken, a number is added before the domain: "annika.martinson2@tlu.ee".
 */
class AccountNameTemplate(private val template: String) {
    init {
        require("{firstName}" in template && "{lastName}" in template) {
            "account name template must contain {firstName} and {lastName}: $template"
        }
        require(template.count { it == '@' } == 1) { "account name template must contain exactly one @" }
    }

    fun nameFor(firstName: String, lastName: String, isTaken: (String) -> Boolean): String {
        val base = template.replace("{firstName}", normalise(firstName)).replace("{lastName}", normalise(lastName))
        if (!isTaken(base)) return base
        val (local, domain) = base.split('@', limit = 2)
        return (2..MAX_SUFFIX).asSequence().map { "$local$it@$domain" }.firstOrNull { !isTaken(it) }
            ?: error("No free account name for this person")
    }

    companion object {
        const val MAX_SUFFIX = 999
        private val MARKS = Regex("\\p{M}+")
        private val SPACES = Regex("\\s+")
        private val NOT_ALLOWED = Regex("[^a-z0-9-]")

        fun normalise(part: String): String {
            val ascii = Normalizer.normalize(part.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
                .replace("ß", "ss").replace("ø", "o").replace("æ", "ae").replace("ł", "l").replace("đ", "d")
            val cleaned = NOT_ALLOWED.replace(SPACES.replace(ascii, "-"), "").replace(Regex("-+"), "-").trim('-')
            return cleaned.ifEmpty { "x" }
        }
    }
}

/** Environment of this installation: service account names differ, e.g. moodle.test.partner@… and moodle.partner@…. */
enum class PortalEnvironment { TEST, LIVE }

/**
 * Names of service accounts (an account for a system rather than a person), from a template with
 * {system} and optionally {partner}, e.g. "{system}.test.{partner}@tlu.ee" in TEST and
 * "{system}.{partner}@tlu.ee" in LIVE: "moodle.test.virosoft@tlu.ee" shows which system and which
 * partner organisation the account is for. The template is chosen by the environment.
 * A number is added when the name is taken: moodle.virosoft2@….
 */
class ServiceAccountNameTemplate(private val environment: PortalEnvironment, private val test: String, private val live: String) {
    init {
        listOf(test, live).forEach {
            require("{system}" in it) { "service account name template must contain {system}: $it" }
            require(it.count { c -> c == '@' } == 1) { "service account name template must contain exactly one @: $it" }
        }
    }

    val template get() = templateFor(environment)

    fun templateFor(env: PortalEnvironment) = if (env == PortalEnvironment.TEST) test else live

    /**
     * [env] is the environment the account is ordered for; without one the portal's own environment is used.
     * [partner] is the partner organisation's name, shortened by [partnerSlug].
     */
    fun nameFor(system: String, isTaken: (String) -> Boolean, env: PortalEnvironment? = null, partner: String? = null): String {
        val base = templateFor(env ?: environment)
            .replace("{system}", AccountNameTemplate.normalise(system))
            .replace("{partner}", partnerSlug(partner))
        if (!isTaken(base)) return base
        val (local, domain) = base.split('@', limit = 2)
        return (2..AccountNameTemplate.MAX_SUFFIX).asSequence().map { "$local$it@$domain" }.firstOrNull { !isTaken(it) }
            ?: error("No free service account name for $system")
    }

    companion object {
        const val MAX_PARTNER_LENGTH = 24
        /** Legal forms left out of the name: "Virosoft OÜ" and "AS Virosoft" both give "virosoft". */
        private val LEGAL_FORMS = setOf(
            "ou", "as", "mtu", "sa", "tu", "uu", "fie", "ky", "oy", "oyj", "ab", "ltd", "llc", "inc", "gmbh", "ag", "sia", "uab", "plc", "bv", "nv",
        )

        /** "Virosoft OÜ" -> "virosoft", "Tartu Ülikool" -> "tartu-ulikool"; at most [MAX_PARTNER_LENGTH] characters. */
        fun partnerSlug(name: String?): String {
            if (name.isNullOrBlank()) return "partner"
            val words = AccountNameTemplate.normalise(name.replace(Regex("[.,&/_]"), " ")).split('-').filter { it.isNotEmpty() }
            val kept = words.filter { it !in LEGAL_FORMS }.ifEmpty { words }
            // whole words while they fit: "devops-68909398" rather than "devops-68909398-cooperat"
            val fitting = kept.runningReduce { acc, w -> "$acc-$w" }.lastOrNull { it.length <= MAX_PARTNER_LENGTH }
            return (fitting ?: kept.first().take(MAX_PARTNER_LENGTH)).ifEmpty { "partner" }
        }
    }
}
