package app.tunvio.ui.screens.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunvio.R
import app.tunvio.data.backend.GOOGLE_WEB_CLIENT_ID
import app.tunvio.ui.components.adaptiveContentWidth

/**
 * Tunvio's OWN account screens — sign in, sign up, password reset.
 *
 * These are Tunvio-backend accounts (username + email + password),
 * used only so likes/playlists sync under the user's own identity.
 * Nothing here touches YouTube, and nothing here can block the app:
 * every screen offers a way back to plain guest use, and while the
 * backend's account endpoints aren't live the forms land on a plain
 * "aren't live yet" message instead of an error loop.
 *
 * Visual identity matches LoginScreen: near-black ground, white
 * primary actions, grey secondary text.
 */

@Composable
fun SignInScreen(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
    onOpenSignUp: () -> Unit,
    onOpenForgot: () -> Unit,
    onContinueAsGuest: () -> Unit,
    viewModel: AccountViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val form by viewModel.signInForm.collectAsStateWithLifecycle()
    var username by remember(account.lastAccountUsername, account.accountUsername) {
        mutableStateOf(account.accountUsername ?: account.lastAccountUsername ?: "")
    }
    var password by remember { mutableStateOf("") }
    var googleNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(form.done) {
        if (form.done) {
            viewModel.consumeSignInDone()
            onSignedIn()
        }
    }

    AccountFormScaffold(
        title = stringResource(R.string.acct_sign_in_title),
        subtitle = stringResource(R.string.acct_sign_in_sub),
        onBack = onBack,
    ) {
        AccountTextField(
            value = username,
            onValueChange = { username = it },
            label = stringResource(R.string.acct_username),
            keyboardType = KeyboardType.Ascii,
        )
        Spacer(Modifier.height(12.dp))
        AccountTextField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.acct_password),
            keyboardType = KeyboardType.Password,
            isPassword = true,
        )
        FormFeedback(form = form, googleNote = googleNote, onContinueAsGuest = onContinueAsGuest)
        Spacer(Modifier.height(20.dp))
        AccountPrimaryButton(
            text = stringResource(R.string.acct_sign_in),
            busy = form.busy,
            onClick = { viewModel.signIn(username, password) },
        )
        Spacer(Modifier.height(10.dp))
        GoogleAccountButton(onNote = { googleNote = it })
        TextButton(
            onClick = onOpenForgot,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.acct_forgot), color = Color(0xFFBDBDBD))
        }
        TextButton(
            onClick = onOpenSignUp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.acct_no_account), color = Color(0xFFBDBDBD))
        }
    }
}

@Composable
fun SignUpScreen(
    onBack: () -> Unit,
    onSignedUp: () -> Unit,
    onOpenSignIn: () -> Unit,
    onContinueAsGuest: () -> Unit,
    viewModel: AccountViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
) {
    val form by viewModel.signUpForm.collectAsStateWithLifecycle()
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var googleNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(form.done) {
        if (form.done) {
            viewModel.consumeSignUpDone()
            onSignedUp()
        }
    }

    AccountFormScaffold(
        title = stringResource(R.string.acct_sign_up_title),
        subtitle = stringResource(R.string.acct_sign_up_sub),
        onBack = onBack,
    ) {
        AccountTextField(
            value = username,
            onValueChange = { username = it },
            label = stringResource(R.string.acct_username),
            keyboardType = KeyboardType.Ascii,
        )
        Spacer(Modifier.height(12.dp))
        AccountTextField(
            value = email,
            onValueChange = { email = it },
            label = stringResource(R.string.acct_email),
            keyboardType = KeyboardType.Email,
        )
        Spacer(Modifier.height(12.dp))
        AccountTextField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.acct_password),
            keyboardType = KeyboardType.Password,
            isPassword = true,
        )
        FormFeedback(form = form, googleNote = googleNote, onContinueAsGuest = onContinueAsGuest)
        Spacer(Modifier.height(20.dp))
        AccountPrimaryButton(
            text = stringResource(R.string.acct_create_account),
            busy = form.busy,
            onClick = { viewModel.signUp(username, email, password) },
        )
        Spacer(Modifier.height(10.dp))
        GoogleAccountButton(onNote = { googleNote = it })
        TextButton(
            onClick = onOpenSignIn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.acct_have_account), color = Color(0xFFBDBDBD))
        }
    }
}

@Composable
fun ForgotPasswordScreen(
    onBack: () -> Unit,
    onFinished: () -> Unit,
    onContinueAsGuest: () -> Unit,
    viewModel: AccountViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
) {
    val form by viewModel.forgotForm.collectAsStateWithLifecycle()
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    // 0 = ask for the email, 1 = code + new password, 2 = done.
    var step by remember { mutableStateOf(0) }

    LaunchedEffect(form.done) {
        if (form.done) {
            viewModel.consumeForgotDone()
            if (step < 2) step += 1
        }
    }

    AccountFormScaffold(
        title = stringResource(R.string.acct_reset_title),
        subtitle = stringResource(
            if (step == 0) R.string.acct_reset_email_sub else R.string.acct_reset_code_sub,
        ),
        onBack = onBack,
    ) {
        when (step) {
            0 -> {
                AccountTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = stringResource(R.string.acct_email),
                    keyboardType = KeyboardType.Email,
                )
                FormFeedback(form = form, googleNote = null, onContinueAsGuest = onContinueAsGuest)
                Spacer(Modifier.height(20.dp))
                AccountPrimaryButton(
                    text = stringResource(R.string.acct_send_code),
                    busy = form.busy,
                    onClick = { viewModel.requestResetCode(email) },
                )
            }
            1 -> {
                AccountTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = stringResource(R.string.acct_code),
                    keyboardType = KeyboardType.NumberPassword,
                )
                Spacer(Modifier.height(12.dp))
                AccountTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = stringResource(R.string.acct_new_password),
                    keyboardType = KeyboardType.Password,
                    isPassword = true,
                )
                FormFeedback(form = form, googleNote = null, onContinueAsGuest = onContinueAsGuest)
                Spacer(Modifier.height(20.dp))
                AccountPrimaryButton(
                    text = stringResource(R.string.acct_reset_title),
                    busy = form.busy,
                    onClick = { viewModel.resetPassword(email, code, newPassword) },
                )
            }
            else -> {
                Text(
                    stringResource(R.string.acct_reset_done),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFBDBDBD),
                )
                Spacer(Modifier.height(20.dp))
                AccountPrimaryButton(
                    text = stringResource(R.string.acct_back_to_sign_in),
                    busy = false,
                    onClick = onFinished,
                )
            }
        }
    }
}

/** Shared chrome: black scaffold, back arrow, title + subtitle, then the form. */
@Composable
private fun AccountFormScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(containerColor = Color(0xFF0A0A0A)) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(maxWidth = 480.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF9E9E9E),
            )
            Spacer(Modifier.height(28.dp))
            content()
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun AccountTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType,
    isPassword: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (isPassword) {
            PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AccountPrimaryButton(
    text: String,
    busy: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = !busy,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White,
            contentColor = Color.Black,
            disabledContainerColor = Color(0xFF3A3A3A),
            disabledContentColor = Color(0xFF9E9E9E),
        ),
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(
                color = Color.Black,
                modifier = Modifier.height(20.dp),
            )
        } else {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * The Google button for Tunvio accounts. Until [GOOGLE_WEB_CLIENT_ID]
 * is configured it is honest about that instead of faking a flow; once
 * the id exists this is the single place the real sign-in starts.
 */
@Composable
private fun GoogleAccountButton(onNote: (String) -> Unit) {
    val notSetUp = stringResource(R.string.acct_google_not_set_up)
    OutlinedButton(
        onClick = {
            if (GOOGLE_WEB_CLIENT_ID.isBlank()) {
                onNote(notSetUp)
            }
        },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) {
        Text(stringResource(R.string.acct_google), fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Error / not-live feedback under a form. When the backend says the
 * account endpoints aren't live yet, the plain message comes with a
 * one-tap way back to guest use — never a dead end.
 */
@Composable
private fun FormFeedback(
    form: AccountViewModel.FormState,
    googleNote: String?,
    onContinueAsGuest: () -> Unit,
) {
    val message = form.error ?: googleNote
    if (message != null) {
        Spacer(Modifier.height(16.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = if (form.error != null) {
                MaterialTheme.colorScheme.error
            } else {
                Color(0xFFBDBDBD)
            },
        )
    }
    if (form.notLive) {
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onContinueAsGuest) {
            Text(stringResource(R.string.login_guest), color = Color(0xFFBDBDBD))
        }
    }
}
