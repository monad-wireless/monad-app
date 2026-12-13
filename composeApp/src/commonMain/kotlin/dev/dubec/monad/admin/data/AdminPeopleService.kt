package dev.dubec.monad.admin.data

import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import dev.dubec.monad.core.data.remote.KtorClient

/**
 * The operator's approvals endpoints (2026-12-13), `/api/admin/people/...`, bearer-authenticated
 * and ROLE_SUPERADMIN on the server. The server is the authorization; this app only draws the
 * screen for operators.
 */
class AdminPeopleService(private val ktorClient: KtorClient) {

    suspend fun pending(token: String): PendingPeopleDto =
        ktorClient.client.get("/api/admin/people/pending") {
            headers { append(HttpHeaders.Authorization, "Bearer $token") }
        }.body()

    /**
     * Approve (`active`) or switch off (`inactive`). The server answers 200 when the access changed
     * and 409 with a sentence when it refused (already in that state, your own account). Both come
     * back as an [AccessResultDto]; any other failure throws.
     */
    suspend fun setAccess(token: String, userId: String, status: String): AccessResultDto = try {
        ktorClient.client.post("/api/admin/people/$userId/access") {
            headers { append(HttpHeaders.Authorization, "Bearer $token") }
            setBody(AccessRequestDto(status))
        }.body()
    } catch (e: ClientRequestException) {
        if (e.response.status.value == 409) e.response.body() else throw e
    }
}

@Serializable
data class PendingPeopleDto(val items: List<PendingPersonDto> = emptyList())

@Serializable
data class PendingPersonDto(
    val id: String,
    val email: String? = null,
    val name: String? = null,
    @SerialName("registered_at") val registeredAt: String,
    val signup: PendingSignupDto? = null,
)

@Serializable
data class PendingSignupDto(
    val platform: String,
    val status: String,
    val source: String? = null,
    @SerialName("signed_up_at") val signedUpAt: String,
)

@Serializable
data class AccessRequestDto(val status: String)

@Serializable
data class AccessResultDto(
    val level: String,
    val message: String,
    val status: String? = null,
) {
    val changed: Boolean get() = level == "success"
}
