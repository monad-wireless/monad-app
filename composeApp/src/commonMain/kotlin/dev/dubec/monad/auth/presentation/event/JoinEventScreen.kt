package dev.dubec.monad.auth.presentation.event

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.koin.koinScreenModel
import dev.dubec.monad.auth.data.dto.GuestPassPreviewDto
import dev.dubec.monad.core.deeplink.PreSessionScreen
import dev.dubec.monad.core.presentation.components.ScreenWithBackNavigation
import dev.dubec.monad.core.presentation.components.button_primary.ButtonPrimary
import dev.dubec.monad.core.presentation.components.filled_input.FilledInput
import dev.dubec.monad.onboarding.presentation.OnboardingStep
import dev.dubec.monad.quests.presentation.components.CardScanner
import dev.icerock.moko.permissions.compose.BindEffect
import dev.icerock.moko.permissions.compose.rememberPermissionsControllerFactory

/**
 * Join an event as a guest (2026-12-09): the visitor scans the event QR on a poster or a card.
 *
 * Scan (or type the code) → the event name and whether it is open → "I am 16 or older" and the
 * same consent text the onboarding shows → Join. The camera opens only on the first stage, and the
 * permission controller is bound here, outside any dialog (see `CardScanner`).
 *
 * [PreSessionScreen] for the same reason as the login screen: a link scanned meanwhile waits.
 *
 * @param initialCode the code of an event QR the phone camera opened the app with (`App()` routes
 *   a parked `DeepLink.EventPass` here). The screen checks it at once, so the visitor sees the
 *   event and the consent without scanning in the app.
 */
class JoinEventScreen(private val initialCode: String? = null) : Screen, PreSessionScreen {
    /**
     * Keyed by the code, as `DeviceScreen` and `MarkerScreen` are by theirs: a second event link
     * replaces this screen, and with the class-name key the new screen would get the old screen
     * model, which has already used its prefill and would ignore the new code.
     */
    override val key: String get() = "join-event-${initialCode ?: ""}"

    @Composable
    override fun Content() {
        val screenModel = koinScreenModel<JoinEventScreenModel>()
        val state by screenModel.state.collectAsState()
        LaunchedEffect(initialCode) {
            initialCode?.let { screenModel.onEvent(JoinEventEvent.Prefill(it)) }
        }
        val permFactory = rememberPermissionsControllerFactory()
        val permissions = remember(permFactory) { permFactory.createPermissionsController() }
        BindEffect(permissions)

        ScreenWithBackNavigation(
            title = "Join an event",
            onBackClick = { screenModel.onEvent(JoinEventEvent.Back) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.error?.let {
                    Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }

                val pass = state.pass
                // A code from a link is being checked: no camera yet. It appears only if that
                // check fails (an error) or the visitor asks to scan another code.
                // Not keyed on isLoading: the first frame comes before the check starts. A failed
                // check bumps scanAttempt, and "Scan another code" does too.
                val checkingLink = pass == null && initialCode != null && state.scanAttempt == 0 && state.error == null
                if (checkingLink) {
                    Text(text = "Checking the event code…", style = MaterialTheme.typography.bodyMedium)
                } else if (pass == null) {
                    Text(
                        text = "Scan the event QR code. You get a guest account for this event only: no email, no password.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    key(state.scanAttempt) {
                        CardScanner(
                            permissions = permissions,
                            trackerOwnsCamera = false,
                            seenCard = null,
                            onCode = { screenModel.onEvent(JoinEventEvent.Scanned(it)) },
                        )
                    }
                    Text(text = "Or type the code under the QR:", style = MaterialTheme.typography.bodyMedium)
                    FilledInput(
                        value = state.typedCode,
                        onValueChange = { screenModel.onEvent(JoinEventEvent.TypedCodeChange(it)) },
                        label = "Event code",
                        errorText = "",
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { screenModel.onEvent(JoinEventEvent.SubmitTypedCode) }),
                    )
                    ButtonPrimary(
                        text = "Check the code",
                        onClick = { screenModel.onEvent(JoinEventEvent.SubmitTypedCode) },
                        isLoading = state.isLoading,
                    )
                } else {
                    PassSummary(pass)
                    if (pass.state == "open") {
                        Text(
                            text = OnboardingStep.TERMS.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(text = OnboardingStep.TERMS.description, style = MaterialTheme.typography.bodySmall)
                        CheckRow(
                            checked = state.ageConfirmed,
                            text = "I am 16 or older.",
                            onChange = { screenModel.onEvent(JoinEventEvent.AgeConfirmedChange(it)) },
                        )
                        CheckRow(
                            checked = state.consentAccepted,
                            text = "I agree to the text above.",
                            onChange = { screenModel.onEvent(JoinEventEvent.ConsentChange(it)) },
                        )
                        Spacer(Modifier.height(4.dp))
                        ButtonPrimary(
                            text = "Join",
                            onClick = { screenModel.onEvent(JoinEventEvent.Join) },
                            isLoading = state.isLoading,
                            enabled = state.canJoin,
                        )
                    }
                    TextButton(onClick = { screenModel.onEvent(JoinEventEvent.ScanAgain) }) {
                        Text("Scan another code")
                    }
                }
            }
        }
    }
}

@Composable
private fun PassSummary(pass: GuestPassPreviewDto) {
    Text(text = pass.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    val line = when (pass.state) {
        "open" -> "Open now, until ${clock(pass.validTo)}."
        "not_started" -> "This event opens at ${clock(pass.validFrom)}. Come back then."
        "ended" -> "This event has ended."
        else -> "This event code no longer works."
    }
    Text(text = line, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CheckRow(checked: Boolean, text: String, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** "2026-12-11T18:00:00+01:00" → "2026-12-11 18:00": the server sends the event's local time. */
private fun clock(iso: String): String = iso.take(16).replace('T', ' ')
