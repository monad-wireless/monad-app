package dev.dubec.monad.notifications.presentation.settings

import dev.dubec.monad.notifications.domain.NotificationPermissionState

data class NotificationSettingsState(
    val notifyGeneral: Boolean = true,
    val notifyCallouts: Boolean = false,
    /** Operators only (2026-12-13): push when an account or signup waits for approval. */
    val notifyAdminAlerts: Boolean = true,
    /** Draws the approval-alert toggle. Not the authorization: the server sends these to operators only. */
    val isOperator: Boolean = false,
    val permission: NotificationPermissionState = NotificationPermissionState.NOT_ASKED,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    /** True when the toggles show the local copy because the server could not be reached. */
    val isOffline: Boolean = false,
    val error: String? = null,
)

sealed interface NotificationSettingsEvent {
    data class SetGeneral(val enabled: Boolean) : NotificationSettingsEvent
    data class SetCallouts(val enabled: Boolean) : NotificationSettingsEvent
    data class SetAdminAlerts(val enabled: Boolean) : NotificationSettingsEvent
    data object AllowNotifications : NotificationSettingsEvent
    data object OpenSystemSettings : NotificationSettingsEvent
    data object Refresh : NotificationSettingsEvent
}
