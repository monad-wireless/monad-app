package dev.dubec.monad.auth.presentation.event

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.koin.koinScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.dubec.monad.core.presentation.components.ScreenWithBackNavigation
import dev.dubec.monad.core.presentation.components.button_primary.ButtonPrimary

/**
 * An event QR scanned on a phone that is already signed in (2026-12-10). See
 * [EventSwitchScreenModel] for the three cases. Pushed over whatever screen is open, so "Stay"
 * and Back return there unchanged.
 */
class EventSwitchScreen(private val code: String) : Screen {
    override val key: String get() = "event-switch-$code"

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = koinScreenModel<EventSwitchScreenModel>()
        val state by screenModel.state.collectAsState()
        LaunchedEffect(code) { screenModel.load(code) }

        ScreenWithBackNavigation(title = "Event code", onBackClick = { navigator.pop() }) {
            val situation = state.situation
            if (state.isLoading || situation == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@ScreenWithBackNavigation
            }
            val event = state.eventLabel ?: "this event"
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(event, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                when (situation) {
                    Situation.AlreadyGuest -> {
                        Text(
                            "You are already in as ${state.accountName ?: "a guest"}. Your quests are on the home screen.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        ButtonPrimary(text = "Back to my quests", onClick = { navigator.pop() })
                    }
                    Situation.QuestRunning -> {
                        Text(
                            "You are signed in as ${state.accountName} and a quest is running. " +
                                "Finish or cancel it first, then scan the event code again.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        ButtonPrimary(text = "Back", onClick = { navigator.pop() })
                    }
                    Situation.CanSwitch -> {
                        Text(
                            "You are signed in as ${state.accountName}. To join $event as a guest, " +
                                "this phone signs out of your account. You can sign in again later with your password.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        ButtonPrimary(text = "Stay signed in", onClick = { navigator.pop() })
                        TextButton(
                            onClick = screenModel::switchToGuest,
                            enabled = !state.isSwitching,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Sign out and join as a guest")
                        }
                    }
                }
            }
        }
    }
}
