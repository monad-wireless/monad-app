package dev.dubec.monad.auth.presentation.login

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.launch
import dev.dubec.monad.auth.data.api.AuthService
import dev.dubec.monad.auth.domain.AuthManager
import dev.dubec.monad.auth.presentation.event.JoinEventScreen
import dev.dubec.monad.auth.presentation.register.RegisterScreen
import dev.dubec.monad.core.autofill.CredentialSave
import dev.dubec.monad.core.navigation.NavigationManager
import dev.dubec.monad.core.util.EmailValidator
import dev.dubec.monad.main.presentation.MainContainerScreen

class LoginScreenModel(
    private val navigationManager: NavigationManager,
    private val authManager: AuthManager,
    private val authService: AuthService
) : StateScreenModel<LoginState>(LoginState()) {
    fun onEvent(event: LoginEvent) {
        when(event) {
            is LoginEvent.CreateAccountButtonClick -> {
                navigationManager.navigateTo(RegisterScreen())
            }
            LoginEvent.JoinEventClick -> {
                navigationManager.navigateTo(JoinEventScreen())
            }
            LoginEvent.ForgotPasswordClick -> {
                // Not a navigation. The TODO this replaces waited on a forgot-password SCREEN,
                // and there is nothing for such a screen to call: `AuthController` has register,
                // login, account-delete and me, and the project has no mail transport, so a reset
                // link could not be sent even if an endpoint existed. The admin login reached the
                // same conclusion and hides its own link (`forgot_password_enabled => false`).
                // Recovery is the researcher, by hand, so the dialog says so.
                mutableState.value = state.value.copy(showPasswordHelp = true)
            }
            LoginEvent.DismissPasswordHelp -> {
                mutableState.value = state.value.copy(showPasswordHelp = false)
            }
            LoginEvent.LoginButtonClick -> {
                login()
            }
            is LoginEvent.OnPasswordFieldChange -> {
                mutableState.value = state.value.copy(
                    password = event.value,
                    passwordError = null,
                    error = null
                )
            }
            is LoginEvent.OnEmailFieldChange -> {
                mutableState.value = state.value.copy(
                    email = event.value,
                    emailError = null,
                    error = null
                )
            }
        }
    }

    private fun login() {
        val email = state.value.email.trim()
        val password = state.value.password

        if (!EmailValidator.isValid(email)) {
            mutableState.value = state.value.copy(emailError = "Invalid email address")
            return
        }

        if (password.isBlank()) {
            mutableState.value = state.value.copy(passwordError = "Password is required")
            return
        }

        screenModelScope.launch {
            mutableState.value = state.value.copy(isLoading = true, error = null)

            try {
                val response = authService.login(email, password)
                authManager.saveUserFromLogin(response.email, response.name, response.token)
                mutableState.value = state.value.copy(isLoading = false)
                // Here and not on the button press: the server has now accepted this pair, so a
                // password manager may offer to save it. Asking earlier would offer to save a
                // password that was about to be refused.
                CredentialSave.request()
                navigationManager.replaceAll(MainContainerScreen())
            } catch (e: Exception) {
                val errorMessage = parseErrorMessage(e)
                mutableState.value = state.value.copy(isLoading = false, error = errorMessage)
            }
        }
    }

    private fun parseErrorMessage(exception: Exception): String {
        val message = exception.message ?: return "Login failed. Please try again"

        val jsonStart = message.indexOf("{\"")
        if (jsonStart != -1) {
            try {
                val jsonPart = message.substring(jsonStart)
                val messageMatch = "\"message\":\"([^\"]+)\"".toRegex().find(jsonPart)
                if (messageMatch != null) {
                    return messageMatch.groupValues[1]
                }
            } catch (e: Exception) {
                // Fall through to default
            }
        }

        return message
    }
}
