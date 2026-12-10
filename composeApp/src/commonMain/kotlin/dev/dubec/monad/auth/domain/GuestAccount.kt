package dev.dubec.monad.auth.domain

/**
 * Whether the signed-in account is a guest minted by an event pass (2026-12-10).
 *
 * The server says so in `guest: true` (join response and `/api/auth/me`), but the local user row
 * has no column for it, and adding one is a database migration on every phone the day before an
 * event. The server mints every guest with an email in one reserved domain
 * (`App\Access\GuestAccountIssuer::GUEST_EMAIL_DOMAIN`, RFC 2606 `.invalid`, so no person can hold
 * one), which makes the domain an exact test. This is the only place the app reads it.
 */
object GuestAccount {
    const val EMAIL_DOMAIN = "guest.monad.invalid"

    fun isGuest(email: String?): Boolean =
        email != null && email.trim().lowercase().endsWith("@$EMAIL_DOMAIN")
}
