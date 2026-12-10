package dev.dubec.monad.auth.presentation.event

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.dubec.monad.auth.data.api.AuthService
import dev.dubec.monad.auth.domain.AuthManager
import dev.dubec.monad.auth.domain.GuestAccount
import dev.dubec.monad.auth.presentation.login.LoginScreen
import dev.dubec.monad.core.deeplink.DeepLink
import dev.dubec.monad.core.deeplink.PendingDeepLink
import dev.dubec.monad.core.navigation.NavigationManager
import kotlinx.coroutines.launch

/**
 * What an event QR does on a phone that is already signed in (2026-12-10).
 *
 * It used to do nothing at all, which looked like a broken scan. Now it says why, and offers the
 * one change that is safe:
 *
 * - [Situation.AlreadyGuest]: a guest scanning a poster again (the poster tells visitors to scan
 *   twice). Nothing changes, so a second scan never mints a second guest account against the cap.
 * - [Situation.QuestRunning]: a quest is in progress on this account. Switching would sign out
 *   under a running recording, so it is refused with a sentence.
 * - [Situation.CanSwitch]: a regular account. "Stay" is the first and default choice; "Join as a
 *   guest" signs this account out through [AuthManager.clearUser] (the Log out path), parks the
 *   event link again and opens the login screen, which routes a parked event link to the join
 *   screen exactly as for a visitor without an account.
 */
class EventSwitchScreenModel(
    private val authManager: AuthManager,
    private val authService: AuthService,
    private val navigationManager: NavigationManager,
) : StateScreenModel<EventSwitchState>(EventSwitchState()) {

    fun load(code: String) {
        if (state.value.code == code && !state.value.isLoading) return
        screenModelScope.launch {
            mutableState.value = EventSwitchState(code = code, isLoading = true)
            val user = authManager.getCurrentUser()
            // The event name is a nicety: a failed preview still lets the person decide.
            val label = runCatching { authService.guestPreview(code).label }.getOrNull()
            val situation = when {
                GuestAccount.isGuest(user?.email) -> Situation.AlreadyGuest
                !user?.activeQuestId.isNullOrBlank() -> Situation.QuestRunning
                else -> Situation.CanSwitch
            }
            mutableState.value = EventSwitchState(
                code = code,
                isLoading = false,
                eventLabel = label,
                accountName = user?.name?.takeIf { it.isNotBlank() } ?: user?.email,
                situation = situation,
            )
        }
    }

    fun switchToGuest() {
        val current = state.value
        if (current.situation != Situation.CanSwitch || current.isSwitching) return
        screenModelScope.launch {
            mutableState.value = current.copy(isSwitching = true)
            authManager.clearUser()
            PendingDeepLink.park(DeepLink.EventPass(current.code))
            navigationManager.replaceAll(LoginScreen())
        }
    }
}

enum class Situation { AlreadyGuest, QuestRunning, CanSwitch }

data class EventSwitchState(
    val code: String = "",
    val isLoading: Boolean = true,
    val isSwitching: Boolean = false,
    val eventLabel: String? = null,
    val accountName: String? = null,
    val situation: Situation? = null,
)
