package app.tunvio.ui.screens.auth

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.tunvio.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tunvio.ui.components.adaptiveContentWidth
import app.tunvio.ui.theme.ExpressivePillShape

/**
 * Guest onboarding. There is no YouTube Music account connection: the app
 * always runs anonymously.
 *
 * First launch asks for a guest name (registered with the Tunvio backend)
 * and enters MainShell with local-first recommendations.
 *
 * Last.fm is intentionally NOT part of this path. It lives in
 * Settings → Integrations / Scrobbling and is fully optional.
 */
@Composable
fun LoginScreen(
    onContinueAsGuest: () -> Unit,
    onGuestNameSubmitted: ((String) -> Unit)? = null,
    onRestoreBackupAndSignIn: ((String) -> Unit)? = null,
    onDismissError: (() -> Unit)? = null,
    errorMessage: String? = null,
    isBusy: Boolean = false,
    onOpenSignIn: (() -> Unit)? = null,
    onOpenSignUp: (() -> Unit)? = null,
    onOpenDownloads: (() -> Unit)? = null,
    onLegacyFriendlyModeChange: (Boolean) -> Unit = {},
    isLegacyFriendlyMode: Boolean = true,
) {
    val context = LocalContext.current
    var restoreReadError by remember { mutableStateOf<String?>(null) }
    // Guest entry asks for a username first (it registers with the
    // Tunvio backend); the dialog's skip path enters guest mode
    // nameless, exactly like before.
    var showGuestNameDialog by remember { mutableStateOf(false) }
    if (showGuestNameDialog && onGuestNameSubmitted != null) {
        GuestNameDialog(
            onSubmit = { name ->
                showGuestNameDialog = false
                onGuestNameSubmitted(name)
            },
            onSkip = {
                showGuestNameDialog = false
                onContinueAsGuest()
            },
        )
    }
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && onRestoreBackupAndSignIn != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not read this backup")
            }
            content.onSuccess {
                restoreReadError = null
                onRestoreBackupAndSignIn(it)
            }.onFailure {
                restoreReadError = it.message ?: "Could not read this backup"
            }
        }
    }

    // First screen, rebuilt in the black Tunvio identity (29 Nov 2026):
    // near-black ground, the logo mark large, a strong TUNVIO wordmark,
    // one plain line, then clean full-width monochrome actions. No
    // gradients, badges, blobs or illustration. All sign-in behaviour and
    // navigation wiring below is unchanged from the previous layout.
    Scaffold(containerColor = Color(0xFF0A0A0A)) { padding ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .adaptiveContentWidth(maxWidth = 480.dp)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.tunvio_logo),
                    contentDescription = "Tunvio",
                    modifier = Modifier.size(124.dp),
                )
                Spacer(Modifier.height(26.dp))
                Text(
                    "TUNVIO",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 5.sp,
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Your music. Nothing else.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFF9E9E9E),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(36.dp))
                Text(
                    "CHOOSE YOUR EXPERIENCE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF8A8A8A),
                    letterSpacing = 1.6.sp,
                )
                Spacer(Modifier.height(10.dp))
                // Classic/Modern picker, restyled as one slim monochrome
                // segmented control (same setting, same callbacks).
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF161616))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ExperienceSegment(
                        title = "Classic",
                        selected = isLegacyFriendlyMode,
                        modifier = Modifier.weight(1f),
                        onClick = { onLegacyFriendlyModeChange(true) },
                    )
                    ExperienceSegment(
                        title = "Modern",
                        selected = !isLegacyFriendlyMode,
                        modifier = Modifier.weight(1f),
                        onClick = { onLegacyFriendlyModeChange(false) },
                    )
                }
                Spacer(Modifier.height(9.dp))
                androidx.compose.animation.AnimatedContent(
                    targetState = isLegacyFriendlyMode,
                    label = "experiencePreferenceDescription",
                ) { classic ->
                    Text(
                        text = if (classic) {
                            "Classic keeps the interface straightforward and reduces visual effects on older devices."
                        } else {
                            "Modern enables the floating glass navigation and richer surface treatments."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF8A8A8A),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(30.dp))

                // Tunvio's own account (optional): username + password
                // against our backend, so likes/playlists sync under
                // the user's identity. Playback never depends on it.
                if (onOpenSignUp != null) {
                    Button(
                        onClick = onOpenSignUp,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black,
                            disabledContainerColor = Color(0xFF3A3A3A),
                            disabledContentColor = Color(0xFF9E9E9E),
                        ),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                    ) {
                        Text(stringResource(R.string.acct_create_account), fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (onOpenSignIn != null) {
                    TextButton(
                        onClick = onOpenSignIn,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.acct_have_account), color = Color(0xFFBDBDBD))
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Guest mode (account-free, local-first) — outlined.
                // Kept as a full entry action of its own: the guest-name
                // flow hangs off this button (see showGuestNameDialog).
                OutlinedButton(
                    onClick = {
                        if (onGuestNameSubmitted != null) {
                            showGuestNameDialog = true
                        } else {
                            onContinueAsGuest()
                        }
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White,
                        disabledContentColor = Color(0xFF9E9E9E),
                    ),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                ) {
                    Text(stringResource(R.string.login_guest), fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.login_guest_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8A8A8A),
                    textAlign = TextAlign.Center,
                )

                if (onRestoreBackupAndSignIn != null) {
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        enabled = !isBusy,
                    ) {
                        Text(stringResource(R.string.login_restore), color = Color(0xFFBDBDBD))
                    }
                }

                if (onOpenDownloads != null) {
                    TextButton(onClick = onOpenDownloads) {
                        Text(stringResource(R.string.login_downloads), color = Color(0xFFBDBDBD))
                    }
                }

                val visibleError = errorMessage ?: restoreReadError
                if (visibleError != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(visibleError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(4.dp))
                    if (onDismissError != null) {
                        TextButton(onClick = {
                            restoreReadError = null
                            onDismissError()
                        }) { Text(stringResource(R.string.gen_dismiss)) }
                    }
                }

                Spacer(Modifier.height(34.dp))
                Text(
                    stringResource(R.string.login_legal),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF6E6E6E),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ExperienceSegment(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.Black else Color(0xFFBDBDBD),
        )
    }
}
