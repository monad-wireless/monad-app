package dev.dubec.monad.auth.presentation.event

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.dubec.monad.auth.data.api.AuthService
import dev.dubec.monad.auth.data.dto.GuestPassPreviewDto
import dev.dubec.monad.auth.domain.AuthManager
import dev.dubec.monad.auth.domain.EventPassCode
import dev.dubec.monad.core.navigation.NavigationManager
import dev.dubec.monad.main.presentation.MainContainerScreen
import dev.dubec.monad.onboarding.presentation.OnboardingStep
import kotlinx.coroutines.launch

data class JoinEventState(
    /** Bumped to recreate the scanner, which reads one code and then goes quiet. */
    val scanAttempt: Int = 0,
    val typedCode: String = "",
    val code: String? = null,
    val pass: GuestPassPreviewDto? = null,
    val ageConfirmed: Boolean = false,
    val consentAccepted: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
) {
    val canJoin: Boolean get() = pass?.state == "open" && ageConfirmed && consentAccepted && !isLoading
}

sealed interface JoinEventEvent {
    data class Scanned(val text: String) : JoinEventEvent

    /** The code an event link opened the screen with. Checked once; a recomposition is a no-op. */
    data class Prefill(val code: String) : JoinEventEvent
    data class TypedCodeChange(val value: String) : JoinEventEvent
    data object SubmitTypedCode : JoinEventEvent
    data class AgeConfirmedChange(val value: Boolean) : JoinEventEvent
    data class ConsentChange(val value: Boolean) : JoinEventEvent
    data object Join : JoinEventEvent
    data object ScanAgain : JoinEventEvent
    data object Back : JoinEventEvent
}

/**
 * Guest login by event QR (2026-12-09): scan → preview → 16+ and consent → join.
 *
 * Nothing is minted before Join. The preview call only says which event the code belongs to and
 * whether it is open, so a visitor who scanned the wrong code, or came a day early, learns it
 * before ticking anything. On Join the server answers with a token, and the account is saved the
 * way a registration saves one: no email or password reaches the phone, the token is the session.
 */
class JoinEventScreenModel(
    private val navigationManager: NavigationManager,
    private val authManager: AuthManager,
    private val authService: AuthService,
) : StateScreenModel<JoinEventState>(JoinEventState()) {

    /** The screen model outlives a recomposition and a rotation; the link is checked once. */
    private var prefilled = false

    fun onEvent(event: JoinEventEvent) {
        when (event) {
            is JoinEventEvent.Scanned -> lookUp(event.text)
            is JoinEventEvent.Prefill -> if (!prefilled) {
                prefilled = true
                mutableState.value = state.value.copy(typedCode = event.code)
                lookUp(event.code)
            }
            is JoinEventEvent.TypedCodeChange -> mutableState.value = state.value.copy(typedCode = event.value, error = null)
            JoinEventEvent.SubmitTypedCode -> lookUp(state.value.typedCode)
            is JoinEventEvent.AgeConfirmedChange -> mutableState.value = state.value.copy(ageConfirmed = event.value, error = null)
            is JoinEventEvent.ConsentChange -> mutableState.value = state.value.copy(consentAccepted = event.value, error = null)
            JoinEventEvent.Join -> join()
            JoinEventEvent.ScanAgain -> mutableState.value = JoinEventState(scanAttempt = state.value.scanAttempt + 1)
            JoinEventEvent.Back -> navigationManager.navigateBack()
        }
    }

    private fun lookUp(text: String) {
        val code = EventPassCode.parse(text)
        if (code == null) {
            mutableState.value = state.value.copy(
                error = "This is not an event code. Scan the QR code of the event.",
                scanAttempt = state.value.scanAttempt + 1,
            )
            return
        }
        screenModelScope.launch {
            mutableState.value = state.value.copy(isLoading = true, error = null)
            try {
                val pass = authService.guestPreview(code)
                mutableState.value = state.value.copy(isLoading = false, code = code, pass = pass)
            } catch (e: Exception) {
                mutableState.value = state.value.copy(
                    isLoading = false,
                    error = serverMessage(e, "Could not check this code. Check the internet connection and try again."),
                    scanAttempt = state.value.scanAttempt + 1,
                )
            }
        }
    }

    private fun join() {
        val current = state.value
        val code = current.code ?: return
        if (!current.canJoin) return
        screenModelScope.launch {
            mutableState.value = state.value.copy(isLoading = true, error = null)
            try {
                val response = authService.guestJoin(code, ageConfirmed = true, consentVersion = OnboardingStep.TERMS_VERSION)
                val token = response.token
                if (token == null) {
                    mutableState.value = state.value.copy(isLoading = false, error = "The server did not open a session. Try again.")
                    return@launch
                }
                // A guest is never an operator, so the registration path is the right one: it sets
                // the participant default and fetches the participant code.
                // The server's generated guest name ("Unpanicked Kyanu Reeves", 2026-12-10); a
                // backend from before it answers null and the home screen says "Hello".
                authManager.saveUserFromRegister(email = response.email, name = response.name, token = token)
                mutableState.value = state.value.copy(isLoading = false)
                navigationManager.replaceAll(MainContainerScreen())
            } catch (e: Exception) {
                mutableState.value = state.value.copy(
                    isLoading = false,
                    error = serverMessage(e, "Could not join. Try again."),
                )
            }
        }
    }

    /** The server's `message` from an error body (Ktor puts the body text into the exception message). */
    private fun serverMessage(exception: Exception, fallback: String): String {
        val message = exception.message ?: return fallback
        val match = "\"message\":\"([^\"]+)\"".toRegex().find(message)
        return match?.groupValues?.get(1) ?: fallback
    }
}
