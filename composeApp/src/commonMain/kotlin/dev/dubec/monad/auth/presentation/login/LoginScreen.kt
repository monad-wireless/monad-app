package dev.dubec.monad.auth.presentation.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import monad.composeapp.generated.resources.Res
import monad.composeapp.generated.resources.field_label_email
import monad.composeapp.generated.resources.field_label_password
import monad.composeapp.generated.resources.login_screen
import monad.composeapp.generated.resources.login_screen_forgot_password
import monad.composeapp.generated.resources.login_screen_join_event
import monad.composeapp.generated.resources.login_screen_login
import monad.composeapp.generated.resources.login_screen_no_acc
import monad.composeapp.generated.resources.login_screen_password_help_body
import monad.composeapp.generated.resources.login_screen_password_help_close
import monad.composeapp.generated.resources.login_screen_password_help_title
import monad.composeapp.generated.resources.login_screen_password_help_write
import monad.composeapp.generated.resources.monad_logo_dark
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.koin.koinScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import dev.dubec.monad.core.config.AppConfig
import dev.dubec.monad.core.deeplink.PreSessionScreen
import dev.dubec.monad.core.presentation.components.button_primary.ButtonPrimary
import dev.dubec.monad.core.presentation.components.filled_input.FilledInput
import dev.dubec.monad.core.util.dismissKeyboardOnTap
import dev.dubec.monad.ui.theme.h1

/**
 * Sign in with an email address and a password.
 *
 * [PreSessionScreen] because a sticker scanned by somebody who is not signed in must wait here
 * rather than be routed onto this form and lost. The link is routed by `App()` once this screen
 * is gone (IP-128, fixed 2026-09-18).
 */
class LoginScreen : Screen, PreSessionScreen {
    @Composable
    override fun Content() {
        val screenModel = koinScreenModel<LoginScreenModel>()
        val state by screenModel.state.collectAsState()
        val keyboardController = LocalSoftwareKeyboardController.current
        val uriHandler = LocalUriHandler.current

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(24.dp)
                .dismissKeyboardOnTap()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(Res.string.login_screen),
                    style = MaterialTheme.typography.h1,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                state.error?.let { error ->
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                FilledInput(
                    value = state.email,
                    onValueChange = { screenModel.onEvent(LoginEvent.OnEmailFieldChange(it)) },
                    label = stringResource(Res.string.field_label_email),
                    errorText = state.emailError ?: "",
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    // Username, not EmailAddress, although the value IS an email address. This is
                    // the login identifier, and a password manager stores a credential as a
                    // username/password PAIR: hinted as EmailAddress the field attracts a
                    // standalone address fill and the pair never forms. Compose Multiplatform
                    // 1.8.2 carries no `ContentType.plus` in common code, so one hint per field is
                    // all there is — and this is the one that has to be right.
                    contentType = ContentType.Username
                )

                Spacer(modifier = Modifier.height(16.dp))

                FilledInput(
                    value = state.password,
                    onValueChange = { screenModel.onEvent(LoginEvent.OnPasswordFieldChange(it)) },
                    label = stringResource(Res.string.field_label_password),
                    errorText = state.passwordError ?: "",
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboardController?.hide()
                            screenModel.onEvent(LoginEvent.LoginButtonClick)
                        }
                    ),
                    contentType = ContentType.Password
                )

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = { screenModel.onEvent(LoginEvent.ForgotPasswordClick) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = stringResource(Res.string.login_screen_forgot_password),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                ButtonPrimary(
                    text = stringResource(Res.string.login_screen_login),
                    onClick = { screenModel.onEvent(LoginEvent.LoginButtonClick) },
                    isLoading = state.isLoading
                )

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(
                    onClick = { screenModel.onEvent(LoginEvent.CreateAccountButtonClick) }
                ) {
                    Text(text = stringResource(Res.string.login_screen_no_acc))
                }

                // Guest login by event QR (2026-12-09): a visitor with no invitation joins with
                // the event's code and gets an account for that event only.
                TextButton(
                    onClick = { screenModel.onEvent(LoginEvent.JoinEventClick) }
                ) {
                    Text(text = stringResource(Res.string.login_screen_join_event))
                }

            }

            // Logo at the bottom
            Image(
                painter = painterResource(Res.drawable.monad_logo_dark),
                contentDescription = "Monad Logo",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(91.dp)
                    .height(30.dp)
            )
        }

        if (state.showPasswordHelp) {
            AlertDialog(
                onDismissRequest = { screenModel.onEvent(LoginEvent.DismissPasswordHelp) },
                title = { Text(text = stringResource(Res.string.login_screen_password_help_title)) },
                text = {
                    Text(
                        text = stringResource(
                            Res.string.login_screen_password_help_body,
                            AppConfig.SUPPORT_EMAIL,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            // `runCatching` because a handset with no mail client configured
                            // throws here rather than doing nothing, and a crash on the login
                            // screen would be a far worse answer than a dialog that just closes.
                            // The address is in the body text above either way, so somebody whose
                            // phone cannot open it can still read it and write from elsewhere.
                            runCatching { uriHandler.openUri("mailto:${AppConfig.SUPPORT_EMAIL}") }
                            screenModel.onEvent(LoginEvent.DismissPasswordHelp)
                        }
                    ) {
                        Text(text = stringResource(Res.string.login_screen_password_help_write))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { screenModel.onEvent(LoginEvent.DismissPasswordHelp) }
                    ) {
                        Text(text = stringResource(Res.string.login_screen_password_help_close))
                    }
                },
            )
        }
    }
}
