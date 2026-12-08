package ee.tlu.partnerservice.accountsync.adapter.client

import ee.tlu.partnerservice.accountsync.application.AccountReply
import ee.tlu.partnerservice.accountsync.application.AccountServiceGateway
import ee.tlu.partnerservice.accountsync.application.RelationshipSnapshot
import ee.tlu.partnerservice.accountsync.domain.ReportedAccountStatus
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import java.util.UUID

/**
 * Calls the account service API (api/account-service.yaml). The RestClient carries a bearer token
 * from the OAuth2 client-credentials flow, so the account service can check the ACCOUNT_WRITER role.
 */
class RestAccountServiceGateway(private val client: RestClient) : AccountServiceGateway {
    override fun putRelationships(personId: UUID, requestId: UUID, stateVersion: Long, snapshot: RelationshipSnapshot): AccountReply {
        val body = mapOf(
            "requestId" to requestId.toString(),
            "stateVersion" to stateVersion,
            "firstName" to snapshot.firstName,
            "lastName" to snapshot.lastName,
            "serviceSystem" to snapshot.serviceSystem,
            "serviceEnvironment" to snapshot.serviceEnvironment,
            "partnerName" to snapshot.partnerName,
            "relationships" to snapshot.relationships.map {
                mapOf(
                    "relationshipId" to it.relationshipId,
                    "roles" to it.roles.sorted(),
                    "entitlements" to it.entitlements.sorted(),
                    "validFrom" to it.validFrom.toString(),
                    "validUntil" to it.validUntil.toString(),
                )
            },
        )
        val reply = client.put()
            .uri("/api/v1/accounts/{source}/{id}/relationships", SOURCE, personId)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .body(Reply::class.java) ?: error("Empty reply from the account service")
        return AccountReply(ReportedAccountStatus.valueOf(reply.accountStatus), reply.accountName)
    }

    data class Reply(val status: String = "", val accountStatus: String = "NONE", val accountName: String? = null)

    companion object {
        const val SOURCE = "PARTNER_PORTAL"
    }
}
