package ee.tlu.partnerservice.report.application

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.ExternalSystem
import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.report.domain.AccessState
import ee.tlu.partnerservice.report.domain.Chart
import ee.tlu.partnerservice.report.domain.ChartType
import ee.tlu.partnerservice.report.domain.Column
import ee.tlu.partnerservice.report.domain.DetailLevel
import ee.tlu.partnerservice.report.domain.Metric
import ee.tlu.partnerservice.report.domain.Report
import ee.tlu.partnerservice.report.domain.ReportKind
import ee.tlu.partnerservice.report.domain.ReportRange
import ee.tlu.partnerservice.report.domain.Slice
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.ForbiddenActionException
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.PageRequest
import ee.tlu.platform.kernel.Role
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

data class ReportQuery(val kind: ReportKind, val range: ReportRange, val partnerId: UUID? = null)

/**
 * Builds reports from the partner, agreement and access data. Read-only; every generated report is
 * written to the audit trail (who, which report, which period), because it can contain personal data.
 */
@Transactional(readOnly = true)
class ReportService(
    private val partners: PartnerRepository,
    private val agreements: AgreementRepository,
    private val requests: AccessRequestRepository,
    private val accounts: AccountSyncService,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    @Transactional
    fun generate(query: ReportQuery, actor: Actor): Report {
        val detail = when {
            actor.has(Role.AUDITOR) -> DetailLevel.DETAILED
            actor.has(Role.PARTNER_MANAGER) -> DetailLevel.PSEUDONYMISED
            else -> throw ForbiddenActionException("Reports are for the partner manager and the auditor")
        }
        val today = LocalDate.now(clock)
        val data = load(query.partnerId, query.range)
        val report = Report(
            id = ids.newId(),
            kind = query.kind,
            range = query.range,
            partnerName = query.partnerId?.let { id -> data.partners.single { it.id == id }.name },
            detail = detail,
            generatedAt = clock.instant(),
            generatedBy = actor.id,
            metrics = metrics(data, today),
            charts = charts(query.kind, data, query.range, today),
            columns = columns(query.kind, detail),
            rows = rows(query.kind, data, detail, today),
        )
        audit.record(
            actor, "REPORT_GENERATED", AGGREGATE, report.id,
            buildMap {
                put("report", query.kind.name)
                put("from", "${query.range.from}")
                put("until", "${query.range.until}")
                put("detail", detail.name)
                query.partnerId?.let { put("partnerId", "$it") }
            },
        )
        return report
    }

    // --- data ---------------------------------------------------------------------------------

    private class Data(val partners: List<Partner>, val agreements: List<Agreement>, val requests: List<AccessRequest>) {
        val partnerById = partners.associateBy { it.id }
        val agreementById = agreements.associateBy { it.id }
    }

    private fun load(partnerId: UUID?, range: ReportRange): Data {
        val selected = if (partnerId != null) {
            listOf(partners.findById(partnerId) ?: throw NotFoundException("Partner"))
        } else {
            allPartners()
        }
        val allAgreements = selected.flatMap { agreements.findByPartner(it.id) }
        val agreementsInRange = allAgreements.filter { range.overlaps(it.period.validFrom, it.period.validUntil) }
        val requestsInRange = allAgreements.flatMap { requests.findByAgreement(it.id) }
            .filter { range.overlaps(it.period.validFrom, it.period.validUntil) }
        // companies are listed when they existed before the end of the period
        val companies = selected.filter { partnerId != null || !it.createdAt.atZone(clock.zone).toLocalDate().isAfter(range.until) }
        return Data(companies, agreementsInRange, requestsInRange)
    }

    private fun allPartners(): List<Partner> {
        val result = mutableListOf<Partner>()
        var page = 0
        while (page < MAX_PAGES) {
            val batch = partners.search(null, null, PageRequest(page++, 100))
            result += batch.items
            if (result.size >= batch.totalElements || batch.items.isEmpty()) break
        }
        return result
    }

    // --- numbers and charts -------------------------------------------------------------------

    private fun state(r: AccessRequest, today: LocalDate) = when (r.status) {
        AccessRequestStatus.MANUAL_REVIEW, AccessRequestStatus.PENDING_APPROVAL -> AccessState.WAITING_CONFIRMATION
        AccessRequestStatus.REVOKED -> AccessState.REVOKED
        AccessRequestStatus.EXPIRED -> AccessState.ENDED
        AccessRequestStatus.APPROVED -> when {
            r.period.contains(today) -> AccessState.ACTIVE
            r.period.validFrom.isAfter(today) -> AccessState.WAITING_ACTIVATION
            else -> AccessState.ENDED
        }
    }

    private fun agreementActive(a: Agreement, today: LocalDate) = a.status == AgreementStatus.APPROVED && a.period.contains(today)

    private fun metrics(data: Data, today: LocalDate): List<Metric> {
        val states = data.requests.groupingBy { state(it, today) }.eachCount()
        return listOf(
            Metric("activeAccounts", "Active accounts", states[AccessState.ACTIVE]?.toLong() ?: 0),
            Metric("waitingActivation", "Waiting for activation", states[AccessState.WAITING_ACTIVATION]?.toLong() ?: 0),
            Metric("waitingConfirmation", "Waiting for confirmation", states[AccessState.WAITING_CONFIRMATION]?.toLong() ?: 0),
            Metric("allAccounts", "All people with access in the period", data.requests.size.toLong()),
            Metric("activeAgreements", "Active agreements", data.agreements.count { agreementActive(it, today) }.toLong()),
            Metric("allAgreements", "Agreements in the period", data.agreements.size.toLong()),
            Metric("companies", "Companies", data.partners.size.toLong()),
        )
    }

    private fun charts(kind: ReportKind, data: Data, range: ReportRange, today: LocalDate): List<Chart> {
        val buckets = range.buckets()
        val accessByState = Chart(
            "accessByState", "People by access status", ChartType.PIE,
            AccessState.entries.map { s -> Slice(s.label, data.requests.count { state(it, today) == s }.toLong()) }.filter { it.value > 0 },
        )
        val peopleByRole = Chart(
            "peopleByRole", "Roles used", ChartType.PIE,
            AffiliationType.entries.map { role -> Slice(roleLabel(role), data.requests.count { role in it.affiliations }.toLong()) }.filter { it.value > 0 },
        )
        val peopleStarting = Chart(
            "peopleStarting", "People starting in the period", ChartType.BAR,
            buckets.map { b -> Slice(b.label, data.requests.count { it.status == AccessRequestStatus.APPROVED && b.contains(it.period.validFrom) }.toLong()) },
        )
        val agreementsByType = Chart(
            "agreementsByType", "Agreements by type", ChartType.PIE,
            data.agreements.groupingBy { it.type }.eachCount().entries.sortedByDescending { it.value }
                .map { Slice(it.key.name.lowercase().replaceFirstChar(Char::uppercase), it.value.toLong()) },
        )
        val agreementsStarting = Chart(
            "agreementsStarting", "Agreements starting in the period", ChartType.BAR,
            buckets.map { b -> Slice(b.label, data.agreements.count { b.contains(it.period.validFrom) }.toLong()) },
        )
        val companiesByStatus = Chart(
            "companiesByStatus", "Companies by status", ChartType.PIE,
            data.partners.groupingBy { it.status }.eachCount().entries.sortedByDescending { it.value }
                .map { Slice(it.key.name.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase), it.value.toLong()) },
        )
        return when (kind) {
            ReportKind.SUMMARY -> listOf(accessByState, peopleByRole, agreementsByType, peopleStarting)
            ReportKind.ACCOUNTS -> listOf(accessByState, peopleByRole, peopleStarting)
            ReportKind.AGREEMENTS -> listOf(agreementsByType, agreementsStarting)
            ReportKind.COMPANIES -> listOf(companiesByStatus)
        }.filter { it.slices.isNotEmpty() }
    }

    // --- tables -------------------------------------------------------------------------------

    private fun columns(kind: ReportKind, detail: DetailLevel): List<Column> {
        val detailed = detail == DetailLevel.DETAILED
        return when (kind) {
            ReportKind.SUMMARY -> listOf(Column("metric", "Figure"), Column("value", "Value"))
            ReportKind.ACCOUNTS -> buildList {
                add(Column("account", "User name"))
                if (detailed) {
                    add(Column("name", "Name"))
                    add(Column("email", "E-mail"))
                    add(Column("nationalId", "Personal code (masked)"))
                }
                addAll(
                    listOf(
                        Column("company", "Company"), Column("agreementNumber", "Agreement"), Column("agreementType", "Agreement type"),
                        Column("roles", "Roles"), Column("systems", "Other systems"), Column("validFrom", "From"), Column("validUntil", "Until"),
                        Column("status", "Access status"), Column("accountStatus", "Account status"),
                    ),
                )
                if (detailed) add(Column("decidedBy", "Confirmed by"))
            }
            ReportKind.AGREEMENTS -> buildList {
                addAll(
                    listOf(
                        Column("agreementId", "Agreement id"), Column("agreementNumber", "Agreement"), Column("company", "Company"),
                        Column("type", "Type"), Column("status", "Status"), Column("validFrom", "From"), Column("validUntil", "Until"),
                        Column("people", "People"), Column("roles", "Roles used"),
                    ),
                )
                if (detailed) {
                    add(Column("createdBy", "Created by"))
                    add(Column("approvedBy", "Approved by"))
                }
            }
            ReportKind.COMPANIES -> buildList {
                addAll(
                    listOf(
                        Column("company", "Company"), Column("registryCode", "Registry code"), Column("status", "Status"),
                        Column("source", "Registered by"), Column("activeAgreements", "Active agreements"),
                        Column("agreements", "Agreements in the period"), Column("activePeople", "Active people"),
                    ),
                )
                if (detailed) add(Column("contacts", "Contact persons"))
            }
        }
    }

    private fun rows(kind: ReportKind, data: Data, detail: DetailLevel, today: LocalDate): List<List<String>> {
        val detailed = detail == DetailLevel.DETAILED
        return when (kind) {
            ReportKind.SUMMARY -> metrics(data, today).map { listOf(it.label, "${it.value}") }
            ReportKind.ACCOUNTS -> data.requests.sortedWith(compareBy({ data.partnerById[it.partnerId]?.name }, { it.period.validFrom })).map { r ->
                val agreement = data.agreementById[r.agreementId]
                val account = r.personId?.let { accounts.view(it) }
                buildList {
                    add(account?.accountName ?: "")
                    if (detailed) {
                        add("${r.requestedPerson.name.firstName} ${r.requestedPerson.name.lastName}")
                        add(r.requestedPerson.email?.value ?: "")
                        add(r.requestedPerson.nationalId?.masked ?: "")
                    }
                    add(data.partnerById[r.partnerId]?.name ?: "")
                    add(agreement?.agreementNumber ?: "")
                    add(agreement?.type?.name ?: "")
                    add(r.affiliations.sorted().joinToString(", ") { roleLabel(it) })
                    add(systems(r))
                    add("${r.period.validFrom}")
                    add("${r.period.validUntil}")
                    add(state(r, today).label)
                    add(account?.status?.name ?: "")
                    if (detailed) add(r.decidedBy ?: "")
                }
            }
            ReportKind.AGREEMENTS -> data.agreements.sortedWith(compareBy({ data.partnerById[it.partnerId]?.name }, { it.period.validFrom })).map { a ->
                buildList {
                    add("${a.id}")
                    add(a.agreementNumber)
                    add(data.partnerById[a.partnerId]?.name ?: "")
                    add(a.type.name)
                    add(a.status.name)
                    add("${a.period.validFrom}")
                    add("${a.period.validUntil}")
                    val people = data.requests.filter { it.agreementId == a.id }
                    add("${people.size}")
                    add(people.flatMap { it.affiliations }.toSortedSet().joinToString(", ") { roleLabel(it) })
                    if (detailed) {
                        add(a.createdBy)
                        add(a.approvedBy ?: "")
                    }
                }
            }
            ReportKind.COMPANIES -> data.partners.sortedBy { it.name }.map { p ->
                val own = data.agreements.filter { it.partnerId == p.id }
                buildList {
                    add(p.name)
                    add(p.registryCode.value)
                    add(p.status.name)
                    add(p.source.name)
                    add("${own.count { agreementActive(it, today) }}")
                    add("${own.size}")
                    add("${data.requests.count { it.partnerId == p.id && state(it, today) == AccessState.ACTIVE }}")
                    if (detailed) add(p.contacts.joinToString("; ") { "${it.name.firstName} ${it.name.lastName} <${it.email.value}>" })
                }
            }
        }
    }

    private fun roleLabel(role: AffiliationType) = role.name.lowercase().replaceFirstChar(Char::uppercase)

    private fun systems(r: AccessRequest) = buildList {
        r.additionalAccess.systems.filter { it != ExternalSystem.OTHER }.forEach { add(if (it == ExternalSystem.OIS) "ÕIS" else "Moodle") }
        r.additionalAccess.otherSystems?.takeIf { it.isNotBlank() }?.let(::add)
    }.joinToString(", ")

    companion object {
        const val AGGREGATE = "Report"
        private const val MAX_PAGES = 100
    }
}
