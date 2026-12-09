package dev.dubec.monad.auth.data.api

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import dev.dubec.monad.auth.data.dto.ChangePasswordRequestDto
import dev.dubec.monad.auth.data.dto.GuestJoinRequestDto
import dev.dubec.monad.auth.data.dto.GuestPassPreviewDto
import dev.dubec.monad.auth.data.dto.LoginRequestDto
import dev.dubec.monad.auth.data.dto.LoginResponseDto
import dev.dubec.monad.auth.data.dto.MeResponseDto
import dev.dubec.monad.auth.data.dto.RegisterRequestDto
import dev.dubec.monad.auth.data.dto.RegisterResponseDto
import dev.dubec.monad.core.data.remote.KtorClient

class AuthService(private val ktorClient: KtorClient) {

    suspend fun login(email: String, password: String): LoginResponseDto {
        val request = LoginRequestDto(email = email, password = password)
        val response = ktorClient.client.post("/api/auth/login") {
            setBody(request)
        }
        return response.body<LoginResponseDto>()
    }

    suspend fun register(email: String, password: String, name: String?): RegisterResponseDto {
        val request = RegisterRequestDto(email = email, password = password, name = name)
        val response = ktorClient.client.post("/api/auth/register") {
            setBody(request)
        }
        return response.body<RegisterResponseDto>()
    }

    /** The event pass behind [code] (already parsed by `EventPassCode`). 404 `AUTH_011` when unknown. */
    suspend fun guestPreview(code: String): GuestPassPreviewDto {
        return ktorClient.client.get("/api/auth/guest/$code").body<GuestPassPreviewDto>()
    }

    /**
     * Mint an anonymous guest account against an event pass. 201 with a token; 400
     * `VALIDATION_115`/`_116`, 403 `AUTH_012` (not open), 404 `AUTH_011`, 409 `AUTH_013` (full).
     */
    suspend fun guestJoin(code: String, ageConfirmed: Boolean, consentVersion: String): RegisterResponseDto {
        val response = ktorClient.client.post("/api/auth/guest") {
            setBody(GuestJoinRequestDto(code = code, ageConfirmed = ageConfirmed, consentVersion = consentVersion))
        }
        return response.body<RegisterResponseDto>()
    }

    suspend fun getMe(token: String): MeResponseDto {
        val response = ktorClient.client.get("/api/auth/me") {
            headers {
                append(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        return response.body<MeResponseDto>()
    }

    /** 400 `AUTH_010` for a wrong current password, never 401, so a refusal cannot read as a lost session. */
    suspend fun changePassword(token: String, currentPassword: String, newPassword: String) {
        ktorClient.client.post("/api/auth/password") {
            headers {
                append(HttpHeaders.Authorization, "Bearer $token")
            }
            setBody(ChangePasswordRequestDto(currentPassword = currentPassword, newPassword = newPassword))
        }
    }

    suspend fun deleteAccount(token: String) {
        ktorClient.client.delete("/api/auth/account") {
            headers {
                append(HttpHeaders.Authorization, "Bearer $token")
            }
        }
    }
}
