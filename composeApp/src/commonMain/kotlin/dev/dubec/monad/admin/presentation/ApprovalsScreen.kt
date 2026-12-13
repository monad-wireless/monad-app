package dev.dubec.monad.admin.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.koin.koinScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import dev.dubec.monad.admin.data.PendingPersonDto
import dev.dubec.monad.core.presentation.components.ScreenWithBackNavigation
import dev.dubec.monad.notifications.domain.NotificationPermissionState

/**
 * Accounts waiting for approval (operators only, 2026-12-13). Reached from the home screen's
 * operator block and from a tapped approval alert.
 *
 * One card per account: who, when, and the beta signup if the person also used the join page.
 * Approve makes the account active; Switch off makes it inactive. Invitations and passwords stay
 * on the console, where the operator writes the email.
 */
class ApprovalsScreen : Screen {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = koinScreenModel<ApprovalsScreenModel>()
        val state by screenModel.state.collectAsState()

        LaunchedEffect(Unit) { screenModel.onResume() }

        ScreenWithBackNavigation(
            title = "Approvals",
            onBackClick = { navigator.pop() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Paper)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PermissionHint(state.permission, screenModel)

                state.message?.let { Text(it, fontSize = 13.sp, color = Good) }
                state.error?.let { Text(it, fontSize = 13.sp, color = Fault) }

                when {
                    state.isLoading && state.items.isEmpty() ->
                        Text("Loading…", fontSize = 14.sp, color = Muted)

                    state.items.isEmpty() && state.error == null ->
                        Text("No account waits for approval.", fontSize = 14.sp, color = Muted)

                    else -> state.items.forEach { person ->
                        PersonCard(
                            person = person,
                            busy = state.busyId == person.id,
                            enabled = state.busyId == null,
                            onApprove = { screenModel.onEvent(ApprovalsEvent.Approve(person.id)) },
                            onSwitchOff = { screenModel.onEvent(ApprovalsEvent.SwitchOff(person.id)) },
                        )
                    }
                }

                OutlinedButton(
                    onClick = { screenModel.onEvent(ApprovalsEvent.Refresh) },
                    enabled = !state.isLoading,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Refresh", color = Accent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    @Composable
    private fun PermissionHint(permission: NotificationPermissionState, screenModel: ApprovalsScreenModel) {
        if (permission == NotificationPermissionState.GRANTED) return
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "This phone does not show approval alerts until you allow notifications.",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = Stale,
            )
            if (permission == NotificationPermissionState.NOT_ASKED) {
                Button(
                    onClick = { screenModel.onEvent(ApprovalsEvent.AllowNotifications) },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow notifications", color = Color.White, fontWeight = FontWeight.SemiBold) }
            } else {
                OutlinedButton(
                    onClick = { screenModel.onEvent(ApprovalsEvent.OpenSystemSettings) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open system settings", color = Accent, fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    @Composable
    private fun PersonCard(
        person: PendingPersonDto,
        busy: Boolean,
        enabled: Boolean,
        onApprove: () -> Unit,
        onSwitchOff: () -> Unit,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(person.email ?: "(no e-mail)", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            person.name?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 13.sp, color = Ink) }
            Text("Registered ${localTime(person.registeredAt)}", fontSize = 12.sp, color = Muted)
            Text(
                text = person.signup?.let { "Beta signup: ${it.platform}, ${it.status}" + (it.source?.let { s -> ", from $s" } ?: "") }
                    ?: "No beta signup with this address.",
                fontSize = 12.sp,
                color = Muted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(
                    onClick = onApprove,
                    enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "Saving…" else "Approve", color = Color.White, fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = onSwitchOff,
                    enabled = enabled,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Switch off", color = Fault, fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    /** The phone's own zone: the operator reads it on the phone. Falls back to the wire string. */
    private fun localTime(iso: String): String = runCatching {
        val t = Instant.parse(iso).toLocalDateTime(TimeZone.currentSystemDefault())
        "${t.date} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
    }.getOrDefault(iso)
}

private val Accent = Color(0xFF5B6ECC)
private val Ink = Color(0xFF0F142F)
private val Muted = Color(0xFF64748B)
private val Paper = Color(0xFFF1F5F9)
private val Stale = Color(0xFF92400E)
private val Fault = Color(0xFFDC2626)
private val Good = Color(0xFF166534)
