package dev.dubec.monad.admin.presentation

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import io.github.aakira.napier.Napier
import io.ktor.client.plugins.ClientRequestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import dev.dubec.monad.admin.data.AdminPeopleService
import dev.dubec.monad.admin.data.PendingPersonDto
import dev.dubec.monad.auth.data.repository.UserRepository
import dev.dubec.monad.notifications.data.NotificationPermissionGate
import dev.dubec.monad.notifications.domain.NotificationPermissionState

data class ApprovalsState(
    val items: List<PendingPersonDto> = emptyList(),
    val isLoading: Boolean = true,
    /** The id of the row whose change is in flight; its buttons are disabled. */
    val busyId: String? = null,
    /** The server's sentence after the last change, success or refusal. */
    val message: String? = null,
    val error: String? = null,
    val permission: NotificationPermissionState = NotificationPermissionState.NOT_ASKED,
)

sealed interface ApprovalsEvent {
    data object Refresh : ApprovalsEvent
    data class Approve(val id: String) : ApprovalsEvent
    data class SwitchOff(val id: String) : ApprovalsEvent
    data object AllowNotifications : ApprovalsEvent
    data object OpenSystemSettings : ApprovalsEvent
}

/**
 * Accounts waiting for approval, for an operator (2026-12-13).
 *
 * The list is the server's "Waiting for approval" tab; a change goes through the server's
 * PersonAccess rule and the row leaves the list only when the server says it changed.
 *
 * Opening the screen also asks for the notification permission when the phone never asked. The
 * participant prompt comes after a first completed quest, and an operator may never complete one;
 * without a grant there is no push token, and every approval alert is skipped for this phone.
 */
class ApprovalsScreenModel(
    private val service: AdminPeopleService,
    private val users: UserRepository,
    private val gate: NotificationPermissionGate,
) : StateScreenModel<ApprovalsState>(ApprovalsState()) {

    init {
        load()
        screenModelScope.launch {
            var permission = gate.state()
            if (permission == NotificationPermissionState.NOT_ASKED) permission = gate.request()
            mutableState.value = mutableState.value.copy(permission = permission)
        }
    }

    fun onEvent(event: ApprovalsEvent) {
        when (event) {
            ApprovalsEvent.Refresh -> load()
            is ApprovalsEvent.Approve -> change(event.id, "active")
            is ApprovalsEvent.SwitchOff -> change(event.id, "inactive")
            ApprovalsEvent.AllowNotifications -> screenModelScope.launch {
                mutableState.value = mutableState.value.copy(permission = gate.request())
            }
            ApprovalsEvent.OpenSystemSettings -> gate.openSystemSettings()
        }
    }

    /** Re-read the OS state: the operator may have come back from system settings. */
    fun onResume() {
        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(permission = gate.state())
        }
    }

    private fun load() {
        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(isLoading = true, error = null)
            val token = users.getCurrentUser()?.token
            if (token == null) {
                mutableState.value = mutableState.value.copy(isLoading = false, error = "Not signed in.")
                return@launch
            }
            try {
                val items = service.pending(token).items
                mutableState.value = mutableState.value.copy(items = items, isLoading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Napier.w("[approvals] list failed: ${e.message}")
                mutableState.value = mutableState.value.copy(isLoading = false, error = describe(e))
            }
        }
    }

    private fun change(id: String, status: String) {
        if (mutableState.value.busyId != null) return
        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(busyId = id, message = null, error = null)
            val token = users.getCurrentUser()?.token
            if (token == null) {
                mutableState.value = mutableState.value.copy(busyId = null, error = "Not signed in.")
                return@launch
            }
            try {
                val result = service.setAccess(token, id, status)
                mutableState.value = mutableState.value.copy(
                    busyId = null,
                    message = result.message,
                    items = if (result.changed) mutableState.value.items.filterNot { it.id == id } else mutableState.value.items,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Napier.w("[approvals] change failed: ${e.message}")
                mutableState.value = mutableState.value.copy(busyId = null, error = describe(e))
            }
        }
    }

    private fun describe(e: Exception): String = when ((e as? ClientRequestException)?.response?.status?.value) {
        401 -> "Your sign-in expired. Sign in again."
        403 -> "This account is not an operator."
        404 -> "That account no longer exists. Refresh the list."
        else -> "The server could not be reached. Try again."
    }
}
