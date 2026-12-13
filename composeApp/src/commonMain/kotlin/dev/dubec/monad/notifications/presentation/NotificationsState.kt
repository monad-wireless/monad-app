package dev.dubec.monad.notifications.presentation

import dev.dubec.monad.core.deeplink.DeepLink
import dev.dubec.monad.notifications.domain.InboxSection

/** Where a tapped row wants to go. Consumed once by the screen, then cleared. */
sealed interface InboxDestination {
    data class Quest(val questId: String) : InboxDestination
    data class Link(val link: DeepLink) : InboxDestination
    /** An admin alert (operators only, 2026-12-13). */
    data object Approvals : InboxDestination
}

data class NotificationsState(
    val sections: List<InboxSection> = emptyList(),
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val destination: InboxDestination? = null,
) {
    val isEmpty: Boolean get() = sections.isEmpty()
}
