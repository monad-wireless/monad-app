package dev.dubec.monad.my_account.presentation

data class MyAccountState(
    val userName: String? = null,
    val userEmail: String = "",
    /** An event-pass guest (`GuestAccount`): no password, and logging out ends the account here. */
    val isGuest: Boolean = false,
    /** A guest asked to log out; the screen says what that ends before it happens. */
    val showGuestLogoutDialog: Boolean = false,
    val isLoading: Boolean = true,
    val showDeleteDialog: Boolean = false,
    val isDeleting: Boolean = false,
    val deleteError: String? = null,
    val showChangePasswordDialog: Boolean = false,
    val isChangingPassword: Boolean = false,
    val changePasswordError: String? = null,
    /** Set after a successful change, so the screen can say so once the dialog has closed. */
    val passwordChanged: Boolean = false
)
