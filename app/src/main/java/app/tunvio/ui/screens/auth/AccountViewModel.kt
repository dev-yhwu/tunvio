package app.tunvio.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunvio.data.backend.AccountCallResult
import app.tunvio.data.backend.AccountError
import app.tunvio.data.backend.AccountValidation
import app.tunvio.data.backend.BackendAccount
import app.tunvio.data.backend.BackendPreferences
import app.tunvio.data.backend.TunvioBackendClient
import app.tunvio.data.local.SessionPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Drives the Tunvio-account screens (sign in / sign up / password
 * reset) and the Settings account row.
 *
 * Accounts are strictly optional: nothing here ever blocks entry or
 * playback, and while the backend's account endpoints aren't live yet
 * every call lands on the NOT_READY message and the user stays a guest.
 */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val client: TunvioBackendClient,
    private val preferences: BackendPreferences,
    private val sessionPreferences: SessionPreferences,
) : ViewModel() {

    /** The persisted backend identity (guest + account session). */
    val account: StateFlow<BackendAccount> = preferences.account
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BackendAccount(),
        )

    /** One form's UI state. [done] pulses true on success; the screen
     *  reacts (navigate) and calls [consumeDone]. */
    data class FormState(
        val busy: Boolean = false,
        val error: String? = null,
        val notLive: Boolean = false,
        val done: Boolean = false,
    )

    private val _signInForm = MutableStateFlow(FormState())
    val signInForm: StateFlow<FormState> = _signInForm.asStateFlow()

    private val _signUpForm = MutableStateFlow(FormState())
    val signUpForm: StateFlow<FormState> = _signUpForm.asStateFlow()

    private val _forgotForm = MutableStateFlow(FormState())
    val forgotForm: StateFlow<FormState> = _forgotForm.asStateFlow()

    fun signIn(username: String, password: String) {
        if (_signInForm.value.busy) return
        val problem = AccountValidation.usernameError(username)
            ?: if (password.isEmpty()) "Enter your password." else null
        if (problem != null) {
            _signInForm.value = FormState(error = problem)
            return
        }
        _signInForm.value = FormState(busy = true)
        viewModelScope.launch {
            _signInForm.value = when (
                val result = client.signIn(AccountValidation.normalizeUsername(username), password)
            ) {
                is AccountCallResult.Success -> FormState(done = true)
                is AccountCallResult.Failure -> result.toFormState()
            }
        }
    }

    fun signUp(username: String, email: String, password: String) {
        if (_signUpForm.value.busy) return
        val problem = AccountValidation.usernameError(username)
            ?: AccountValidation.emailError(email)
            ?: AccountValidation.passwordError(password)
        if (problem != null) {
            _signUpForm.value = FormState(error = problem)
            return
        }
        _signUpForm.value = FormState(busy = true)
        viewModelScope.launch {
            _signUpForm.value = when (
                val result = client.signUp(
                    AccountValidation.normalizeUsername(username),
                    AccountValidation.normalizeEmail(email),
                    password,
                )
            ) {
                is AccountCallResult.Success -> FormState(done = true)
                is AccountCallResult.Failure -> result.toFormState()
            }
        }
    }

    /** Step 1 of the reset flow: ask for the code email. */
    fun requestResetCode(email: String) {
        if (_forgotForm.value.busy) return
        val problem = AccountValidation.emailError(email)
        if (problem != null) {
            _forgotForm.value = FormState(error = problem)
            return
        }
        _forgotForm.value = FormState(busy = true)
        viewModelScope.launch {
            _forgotForm.value = when (
                val result = client.requestPasswordReset(AccountValidation.normalizeEmail(email))
            ) {
                is AccountCallResult.Success -> FormState(done = true)
                is AccountCallResult.Failure -> result.toFormState()
            }
        }
    }

    /** Step 2 of the reset flow: code + new password. */
    fun resetPassword(email: String, code: String, newPassword: String) {
        if (_forgotForm.value.busy) return
        val problem = AccountValidation.emailError(email)
            ?: AccountValidation.codeError(code)
            ?: AccountValidation.passwordError(newPassword)
        if (problem != null) {
            _forgotForm.value = FormState(error = problem)
            return
        }
        _forgotForm.value = FormState(busy = true)
        viewModelScope.launch {
            _forgotForm.value = when (
                val result = client.resetPassword(
                    AccountValidation.normalizeEmail(email),
                    code.trim(),
                    newPassword,
                )
            ) {
                is AccountCallResult.Success -> FormState(done = true)
                is AccountCallResult.Failure -> result.toFormState()
            }
        }
    }

    /**
     * Signs out of the Tunvio account: the session is dropped, the
     * guest identity underneath takes over again, and the user simply
     * continues as a guest. Local likes/playlists are never touched.
     */
    fun signOut() {
        viewModelScope.launch {
            runCatching { preferences.clearAccountSession() }
            runCatching { sessionPreferences.enterGuestMode() }
        }
    }

    fun consumeSignInDone() {
        _signInForm.value = FormState()
    }

    fun consumeSignUpDone() {
        _signUpForm.value = FormState()
    }

    fun consumeForgotDone() {
        _forgotForm.value = FormState()
    }

    fun resetForms() {
        _signInForm.value = FormState()
        _signUpForm.value = FormState()
        _forgotForm.value = FormState()
    }

    private fun AccountCallResult.Failure.toFormState(): FormState {
        val accountError = this.error
        return FormState(
            error = accountError.message,
            notLive = accountError == AccountError.NOT_READY,
        )
    }
}
