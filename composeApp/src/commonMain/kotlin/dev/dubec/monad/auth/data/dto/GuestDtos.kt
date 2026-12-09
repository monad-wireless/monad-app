package dev.dubec.monad.auth.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `GET /api/auth/guest/{code}`: the event pass behind a scanned QR (2026-12-09).
 *
 * [state] is `open`, `not_started`, `ended` or `revoked`. Only `open` lets the visitor join; the
 * other three are said in words on the join screen. Times are ISO 8601 with an offset.
 */
@Serializable
data class GuestPassPreviewDto(
    val label: String,
    val state: String,
    @SerialName("valid_from") val validFrom: String,
    @SerialName("valid_to") val validTo: String,
)

/** `POST /api/auth/guest`. The answer has the shape of [RegisterResponseDto] (always a token). */
@Serializable
data class GuestJoinRequestDto(
    val code: String,
    @SerialName("age_confirmed") val ageConfirmed: Boolean,
    @SerialName("consent_version") val consentVersion: String,
)
